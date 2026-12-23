package fr.monposte

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

class SpotifyError(val code: Int, val reason: String, message: String) : IOException(message)

data class Device(val id: String, val name: String, val type: String, val active: Boolean)

data class Playback(
    val playing: Boolean, val title: String, val sub: String, val image: String,
    val itemUri: String, val contextUri: String, val progressMs: Long, val durationMs: Long,
    val deviceId: String, val deviceName: String, val onPhone: Boolean, val at: Long,
) {
    fun position(now: Long) = (if (playing) progressMs + (now - at) else progressMs).coerceIn(0, durationMs.coerceAtLeast(0))
}

data class Chapter(val uri: String, val title: String, val number: Int, val durationMs: Long, val done: Boolean, val resumeMs: Long)

private fun JsonElement?.obj() = this as? JsonObject
private fun JsonElement?.arr() = (this as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
private fun JsonObject?.str(k: String) = (this?.get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject?.long(k: String) = (this?.get(k) as? JsonPrimitive)?.longOrNull ?: 0
private fun JsonObject?.bool(k: String) = (this?.get(k) as? JsonPrimitive)?.booleanOrNull
private fun JsonObject?.image() = this?.get("images").arr().firstOrNull().str("url")

class Spotify(private val store: Store) {
    var apiBase = "https://api.spotify.com/v1"
    var accountsBase = "https://accounts.spotify.com"

    private val refreshLock = Mutex()
    private var verifier = ""
    private var state = ""

    private fun random(n: Int) = Base64.encodeToString(
        ByteArray(n).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    )

    // --- Connexion (PKCE, sans secret) ---

    fun loginUri(): Uri {
        verifier = random(48); state = random(16)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
        return Uri.parse("$accountsBase/authorize").buildUpon()
            .appendQueryParameter("client_id", store.data.clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("show_dialog", "true")
            .build()
    }

    suspend fun finishLogin(uri: Uri) {
        if (state.isEmpty() || uri.getQueryParameter("state") != state) throw SpotifyError(0, "STATE", "Connexion expirée, recommencez.")
        val code = uri.getQueryParameter("code") ?: throw SpotifyError(0, "DENIED", "Connexion refusée sur la page Spotify.")
        token("grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT, "code_verifier" to verifier)
        state = ""; verifier = ""
        val me = get("/me")
        store.update { it.copy(account = me.str("display_name").ifEmpty { me.str("id") }) }
    }

    fun logout() = store.update { it.copy(tokens = null, account = "") }

    private suspend fun token(vararg form: Pair<String, String>) {
        val body = (form.toList() + ("client_id" to store.data.clientId)).joinToString("&") { "${it.first}=${Uri.encode(it.second)}" }
        val (code, text, _) = raw("POST", "$accountsBase/api/token", body, "application/x-www-form-urlencoded", null)
        val o = parse(text)
        if (code !in 200..299) {
            if (o.str("error") == "invalid_grant") store.update { it.copy(tokens = null) }
            throw SpotifyError(code, o.str("error"), "Connexion Spotify refusée : ${o.str("error_description").ifEmpty { "erreur $code" }}")
        }
        val old = store.data.tokens?.refresh.orEmpty()
        store.update {
            it.copy(tokens = Tokens(o.str("access_token"), o.str("refresh_token").ifEmpty { old },
                System.currentTimeMillis() + o.long("expires_in") * 1000))
        }
    }

    private suspend fun access(force: Boolean = false, stale: String = ""): String = refreshLock.withLock {
        val t = store.data.tokens ?: throw SpotifyError(401, "LOGGED_OUT", "Spotify n'est pas connecté.")
        val expired = t.expiresAt - System.currentTimeMillis() < 60_000
        if (expired || (force && t.access == stale)) token("grant_type" to "refresh_token", "refresh_token" to t.refresh)
        store.data.tokens!!.access
    }

    // --- HTTP ---

    private fun parse(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    private suspend fun raw(method: String, url: String, body: String?, type: String, bearer: String?): Triple<Int, String, Long> =
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 12000
                bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                if (method != "GET") {
                    val bytes = body.orEmpty().toByteArray()
                    c.doOutput = true; c.setRequestProperty("Content-Type", type)
                    c.setFixedLengthStreamingMode(bytes.size); c.outputStream.use { it.write(bytes) }
                }
                val code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
                Triple(code, text, c.getHeaderField("Retry-After")?.toLongOrNull() ?: 0)
            } finally { c.disconnect() }
        }

    private suspend fun call(method: String, path: String, body: JsonObject? = null): JsonObject? {
        var token = access()
        repeat(3) { attempt ->
            val (code, text, wait) = raw(method, apiBase + path, body?.toString(), "application/json", token)
            val err = parse(text)?.get("error").obj()
            when {
                code in 200..299 -> return parse(text)
                code == 401 && attempt == 0 -> token = access(force = true, stale = token)
                // Un quota épuisé ne se réessaie pas ; une rafale, si l'attente est courte.
                code == 429 && err.str("reason") != "QUOTA_EXCEEDED" && wait in 0..5 && attempt < 2 -> delay((wait + 1) * 1000)
                else -> throw SpotifyError(code, err.str("reason"), "Spotify : ${err.str("message").ifEmpty { "erreur $code" }}")
            }
        }
        throw SpotifyError(429, "RATE", "Spotify est trop sollicité, réessayez dans un instant.")
    }

    private suspend fun get(path: String) = call("GET", path)

    // --- Catalogue ---

    private fun item(o: JsonObject, kind: Kind, shelf: Shelf): Item = Item(
        id = o.str("id"), uri = o.str("uri"), kind = kind, shelf = shelf, title = o.str("name"), image = o.image(),
        sub = when (kind) {
            Kind.SHOW -> "Série"
            Kind.ALBUM -> o["artists"].arr().joinToString { it.str("name") }.ifEmpty { "Album" }
            Kind.BOOK -> o["authors"].arr().joinToString { it.str("name") }.ifEmpty { "Livre audio" }
            Kind.PLAYLIST -> "Playlist"
            Kind.ARTIST -> "Artiste"
        },
        chapters = if (kind == Kind.BOOK) o.long("total_chapters").toInt() else 0,
    )

    suspend fun search(q: String, shelf: Shelf): List<Item> {
        val kinds = when (shelf) {
            Shelf.STORY -> listOf(Kind.SHOW to "show", Kind.ALBUM to "album")
            Shelf.BOOK -> listOf(Kind.BOOK to "audiobook")
            Shelf.PLAYLIST -> listOf(Kind.PLAYLIST to "playlist")
            Shelf.ARTIST -> listOf(Kind.ARTIST to "artist")
        }
        val r = get("/search?q=${Uri.encode(q)}&type=${kinds.joinToString(",") { it.second }}&limit=10")
        return kinds.flatMap { (k, t) -> r?.get(t + "s").obj()?.get("items").arr().map { item(it, k, shelf) } }
    }

    suspend fun fromLink(type: String, id: String): Item = when (type) {
        "artist" -> item(get("/artists/$id")!!, Kind.ARTIST, Shelf.ARTIST)
        "playlist" -> item(get("/playlists/$id")!!, Kind.PLAYLIST, Shelf.PLAYLIST)
        "album" -> item(get("/albums/$id")!!, Kind.ALBUM, Shelf.STORY)
        "audiobook" -> item(get("/audiobooks/$id")!!, Kind.BOOK, Shelf.BOOK)
        // Spotify partage aussi les livres audio avec un lien « show ».
        else -> try { item(get("/shows/$id")!!, Kind.SHOW, Shelf.STORY) } catch (e: SpotifyError) {
            if (e.code !in listOf(400, 404)) throw e
            item(get("/audiobooks/$id")!!, Kind.BOOK, Shelf.BOOK)
        }
    }

    suspend fun episodes(show: Item): List<Episode> =
        get("/shows/${show.id}/episodes?limit=50")?.get("items").arr().map { o ->
            val r = o["resume_point"].obj()
            Episode(
                id = o.str("id"), uri = o.str("uri"), title = o.str("name"), image = o.image().ifEmpty { show.image },
                date = o.str("release_date"), durationMs = o.long("duration_ms"), done = r.bool("fully_played") == true,
                resumeMs = r.long("resume_position_ms"),
                playable = o.bool("is_playable") != false && o["restrictions"].obj() == null,
                showId = show.id, showTitle = show.title,
            )
        }

    suspend fun chapters(book: Item): List<Chapter> {
        val out = mutableListOf<Chapter>()
        while (true) {
            val page = get("/audiobooks/${book.id}/chapters?limit=50&offset=${out.size}")
            val rows = page?.get("items").arr()
            rows.forEach { o ->
                val r = o["resume_point"].obj()
                out += Chapter(o.str("uri"), o.str("name"), o.long("chapter_number").toInt(), o.long("duration_ms"),
                    r.bool("fully_played") == true, r.long("resume_position_ms"))
            }
            if (rows.isEmpty() || page.str("next").isEmpty()) return out
        }
    }

    // --- Lecture ---

    suspend fun devices(): List<Device> = get("/me/player/devices")?.get("devices").arr()
        .filter { it.bool("is_restricted") != true && it.str("id").isNotEmpty() }
        .map { Device(it.str("id"), it.str("name"), it.str("type"), it.bool("is_active") == true) }

    suspend fun playback(): Playback? {
        val asked = System.currentTimeMillis()
        val o = get("/me/player?additional_types=track,episode") ?: return null
        val i = o["item"].obj() ?: return null
        val parent = i["album"].obj() ?: i["show"].obj() ?: i["audiobook"].obj()
        val dev = o["device"].obj()
        return Playback(
            playing = o.bool("is_playing") == true, title = i.str("name"),
            sub = i["artists"].arr().joinToString { it.str("name") }.ifEmpty { parent.str("name") },
            image = i.image().ifEmpty { parent.image() }, itemUri = i.str("uri"), contextUri = o["context"].obj().str("uri"),
            progressMs = o.long("progress_ms"), durationMs = i.long("duration_ms"),
            deviceId = dev.str("id"), deviceName = dev.str("name"), onPhone = dev.str("type") in listOf("Smartphone", "Tablet"), at = asked,
        )
    }

    suspend fun play(device: String, context: String?, uri: String?, positionMs: Long, queue: List<String> = emptyList()) {
        val body = buildJsonObject {
            if (context != null) {
                put("context_uri", context)
                if (uri != null) putJsonObject("offset") { put("uri", uri) }
            } else putJsonArray("uris") { queue.forEach { add(it) } }
            if (positionMs > 0) put("position_ms", positionMs)
        }
        call("PUT", "/me/player/play?device_id=${Uri.encode(device)}", body)
    }

    suspend fun resume() { call("PUT", "/me/player/play", JsonObject(emptyMap())) }
    suspend fun pause() { call("PUT", "/me/player/pause") }
    suspend fun next() { call("POST", "/me/player/next") }
    suspend fun previous() { call("POST", "/me/player/previous") }
    suspend fun transfer(device: String) {
        call("PUT", "/me/player", buildJsonObject { putJsonArray("device_ids") { add(device) } })
    }

    companion object {
        const val REDIRECT = "monposte://callback"
        const val SCOPES = "user-read-playback-state user-modify-playback-state user-read-playback-position " +
            "user-library-read playlist-read-private playlist-read-collaborative"
    }
}
