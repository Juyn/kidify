package fr.monposte

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class Shelf(val label: String) { STORY("Histoires"), BOOK("Livres"), PLAYLIST("Playlists"), ARTIST("Artistes") }
enum class Kind { SHOW, ALBUM, BOOK, PLAYLIST, ARTIST }

@Serializable
data class Item(
    val id: String, val uri: String, val kind: Kind, val shelf: Shelf,
    val title: String, val sub: String = "", val image: String = "",
    val on: Boolean = true, val fav: Boolean = false,
    /** Avancement connu d'un livre, pour l'affichage. */
    val chapter: Int = 0, val chapters: Int = 0,
)

@Serializable
data class Tokens(val access: String, val refresh: String, val expiresAt: Long)

@Serializable
data class Data(
    val items: List<Item> = emptyList(),
    val schedule: Schedule = Schedule(),
    val meter: BookMeter = BookMeter(),
    val overrideUntil: Long = 0,
    val clientId: String = "",
    val tokens: Tokens? = null,
    val account: String = "",
    val pinSalt: String = "", val pinHash: String = "",
    val biometric: Boolean = false,
    val pinFails: Int = 0, val pinBlockedUntil: Long = 0,
    /** Dernière lecture, pour « Continuer ». */
    val last: LastPlay? = null,
)

@Serializable
data class LastPlay(val itemId: String, val episodeUri: String = "", val title: String, val sub: String, val image: String)

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

class Store(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("data", Context.MODE_PRIVATE)
    var data by mutableStateOf(load())
        private set

    private fun load(): Data =
        prefs.getString("json", null)?.let { runCatching { json.decodeFromString<Data>(it) }.getOrNull() } ?: Data()

    @Synchronized
    fun update(change: (Data) -> Data) {
        val next = change(data)
        if (next == data) return
        data = next
        prefs.edit().putString("json", json.encodeToString(next)).apply()
    }

    fun setItem(id: String, change: (Item) -> Item) =
        update { d -> d.copy(items = d.items.map { if (it.id == id) change(it) else it }) }

    fun add(item: Item) = update { d -> if (d.items.any { it.id == item.id }) d else d.copy(items = d.items + item) }
    fun remove(id: String) = update { d -> d.copy(items = d.items.filter { it.id != id }) }

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        update { it.copy(pinSalt = b64(salt), pinHash = hash(pin, salt), pinFails = 0, pinBlockedUntil = 0) }
    }

    fun blockedFor(): Long = (data.pinBlockedUntil - System.currentTimeMillis()).coerceIn(0, BLOCK_MS)

    /** Cinq erreurs bloquent la saisie pendant une minute. */
    fun checkPin(pin: String): Boolean {
        if (blockedFor() > 0) return false
        val good = MessageDigest.isEqual(hash(pin, Base64.decode(data.pinSalt, Base64.NO_WRAP)).toByteArray(), data.pinHash.toByteArray())
        update {
            val fails = if (good) 0 else it.pinFails + 1
            if (fails >= 5) it.copy(pinFails = 0, pinBlockedUntil = System.currentTimeMillis() + BLOCK_MS) else it.copy(pinFails = fails)
        }
        return good
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun hash(pin: String, salt: ByteArray) = b64(
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 40_000, 256)).encoded
    )

    private companion object { const val BLOCK_MS = 60_000L }
}
