package fr.monposte

import android.app.*
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class App : Application() {
    lateinit var engine: Engine
        private set

    override fun onCreate() {
        super.onCreate()
        engine = Engine(this)
        engine.scheduleCut()
    }
}

val Context.engine get() = (applicationContext as App).engine

private const val SPOTIFY = "com.spotify.music"

/** Lecture, horaires et compteur. Tout passe par ici, écran allumé ou non. */
class Engine(private val app: App) {
    val store = Store(app)
    val spotify = Spotify(store)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var playback by mutableStateOf<Playback?>(null); private set
    private var busy = false
    /** Une nouvelle écoute se prépare : le lecteur montre déjà le titre demandé. */
    var launching by mutableStateOf(false); private set
    /** Ce que l'utilisateur vient de demander, affiché sans attendre la réponse de Spotify. */
    private var wanted by mutableStateOf<Boolean?>(null)
    private var sent: Boolean? = null
    private var check: Job? = null
    val playing get() = wanted ?: (playback?.playing == true)
    /** Sortie tout juste choisie ("" pour ce téléphone), le temps que Spotify suive. */
    var picked by mutableStateOf<String?>(null); private set
    /** Message court pour l'enfant ; le détail reste côté parent. */
    var trouble by mutableStateOf(false)
    var lastError by mutableStateOf(""); private set
    var episodes by mutableStateOf<Map<String, List<Episode>>>(emptyMap()); private set
    var uiVisible = false
        set(v) { field = v; if (v) { startPolling(); linkSpotify() } else if (!GuardService.running) unlinkSpotify() }

    private var poller: Job? = null
    private var lastTick = 0L
    private var episodesAt = 0L
    /** Appareil choisi dans l'app, tant qu'elle tourne. */
    private var chosenDevice = ""
    /** Chapitres du livre lancé depuis l'app. */
    private var chapterUris: List<String> = emptyList()

    fun now(): LocalDateTime = LocalDateTime.now()
    fun today(): LocalDate = LocalDate.now()
    private fun overrideUntil(): LocalDateTime? = store.data.overrideUntil.takeIf { it > 0 }
        ?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()) }

    fun allowed() = Rules.allowed(store.data.schedule, now(), overrideUntil())
    fun nextCut(): LocalDateTime = Rules.nextCut(store.data.schedule, now(), overrideUntil())
    fun nextOpen(): LocalDateTime = Rules.nextOpen(store.data.schedule, now())
    fun rollMeter() = store.update { it.copy(meter = it.meter.rolled(today())) }

    // --- Horaires ---

    fun setSchedule(s: Schedule) { store.update { it.copy(schedule = s) }; scheduleCut(); if (!allowed()) GuardService.start(app) }

    fun grant(minutes: Int) {
        store.update { it.copy(overrideUntil = System.currentTimeMillis() + minutes * 60_000L) }
        scheduleCut()
    }

    fun canBeExact() = app.getSystemService(AlarmManager::class.java).canSchedule()
    private fun AlarmManager.canSchedule() = Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()

    fun scheduleCut() {
        val am = app.getSystemService(AlarmManager::class.java)
        val at = nextCut().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = PendingIntent.getBroadcast(app, 1, Intent(app, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (am.canSchedule()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /**
     * Coupe d'abord sur le téléphone, sans réseau, puis chez Spotify pour les enceintes Connect.
     * Rend vrai quand Spotify confirme que plus rien ne joue.
     */
    suspend fun cut(): Boolean {
        check?.cancel(); wanted = null
        val audio = app.getSystemService(AudioManager::class.java)
        if (audio.isMusicActive) {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
        if (store.data.tokens == null) return true
        return try {
            if (spotify.playback()?.playing == true) { spotify.pause(); delay(1500) }
            playback = spotify.playback()
            (playback?.playing != true).also { if (it) unlinkSpotify() }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { note(e); false }
    }

    // --- Suivi ---

    private fun startPolling() {
        if (poller?.isActive == true) return
        lastTick = 0
        poller = scope.launch {
            while (uiVisible || GuardService.running) {
                val awake = uiVisible || allowed()
                if (awake) refresh()
                delay(if (!awake) 60_000 else if (playback?.playing == true) 8_000 else 15_000)
            }
        }
    }

    fun keepPolling() = startPolling()

    /** Rend l'état annoncé par Spotify, vrai si ça joue, ou null si on n'a rien pu lire. */
    suspend fun refresh(): Boolean? {
        rollMeter()
        if (store.data.tokens == null) return null
        try {
            val before = playback
            val now = spotify.playback()
            meter(before, now)
            now?.let { remember(it) }
            // Changée depuis Spotify ou Android : on suit la nouvelle sortie.
            if (!busy && picked == null && now?.playing == true && now.deviceId != chosenDevice) chosenDevice = ""
            playback = wanted?.let { now?.copy(playing = it) } ?: now
            return now?.playing == true
        } catch (e: CancellationException) { throw e } catch (e: Exception) { note(e); return null }
    }

    /** Ajoute le temps réel écoulé quand un livre jouait au relevé précédent. */
    private fun meter(before: Playback?, after: Playback?) {
        val t = SystemClock.elapsedRealtime()
        val gap = if (lastTick == 0L) 0 else t - lastTick
        lastTick = t
        val bookPlaying = before?.playing == true && isBook(before) && after != null && isBook(after)
        if (bookPlaying && gap in 1..60_000) store.update { it.copy(meter = it.meter.plus(gap)) }
    }

    /** Spotify nomme un livre tantôt « audiobook », tantôt « show » : seul l'identifiant est sûr. */
    private fun isBook(p: Playback): Boolean {
        val d = store.data
        return p.itemUri in chapterUris || d.items.any {
            it.kind == Kind.BOOK && (it.isContextOf(p) || (d.last?.itemId == it.id && d.last.episodeUri == p.itemUri))
        }
    }

    private fun Item.isContextOf(p: Playback) = p.contextUri.substringAfterLast(':') == id

    private fun remember(p: Playback) {
        if (!p.playing) return
        val d = store.data
        val item = d.items.firstOrNull { it.isContextOf(p) }
            ?: d.items.firstOrNull { it.id == d.last?.itemId && (d.last.episodeUri == p.itemUri || p.itemUri in chapterUris) } ?: return
        val single = item.kind == Kind.SHOW || item.kind == Kind.BOOK
        val next = LastPlay(item.id, if (single) p.itemUri else "",
            if (item.kind == Kind.SHOW) p.title else item.title,
            if (item.kind == Kind.SHOW) item.title else if (item.kind == Kind.BOOK) p.title else item.sub,
            p.image.ifEmpty { item.image })
        if (next != d.last) store.update { it.copy(last = next) }
    }

    private fun note(e: Exception) {
        Log.w("MonPoste", e.toString())
        lastError = e.message ?: e.javaClass.simpleName
    }

    private fun act(block: suspend () -> Unit) {
        if (busy) return
        busy = true; trouble = false
        check?.cancel()
        scope.launch {
            try { block(); settle() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                note(e); trouble = true; wanted = null; picked = null
            } finally { busy = false; launching = false }
            confirm()
        }
    }

    /** Envoie la dernière demande : plusieurs appuis rapides finissent sur le bon état. */
    private suspend fun settle() {
        while (true) {
            val w = wanted ?: return
            if (w == sent) return
            if (w) resume() else spotify.pause()
            sent = w
        }
    }

    /** Spotify met parfois quelques secondes à annoncer le nouvel état : on garde l'affichage demandé d'ici là. */
    private fun confirm() {
        check?.cancel()
        check = scope.launch {
            for (i in 1..4) {
                delay(900)
                if (refresh() == wanted || wanted == null) break
            }
            wanted = null; picked = null
            refresh()
        }
    }

    private fun show(play: Boolean) {
        val t = System.currentTimeMillis()
        wanted = play
        playback = playback?.let { it.copy(playing = play, progressMs = it.position(t), at = t) }
    }

    // --- Lecture ---

    private suspend fun guarded(block: suspend () -> Unit) {
        if (!allowed()) { wanted = null; return }
        GuardService.start(app)
        block()
    }

    fun toggle() {
        val play = !playing
        if (play && playback == null && store.data.last == null) return
        if (!busy) sent = null
        show(play)
        act { }
    }

    private suspend fun resume() {
        val p = playback
        if (p != null && p.deviceId.isNotEmpty()) {
            if (bookBlocked(p)) { wanted = null; return }
            try { guarded { spotify.resume() }; return } catch (e: SpotifyError) { if (e.code != 404) throw e }
        }
        // Plus d'appareil actif : on relance la dernière écoute.
        val l = store.data.last
        val item = store.data.items.firstOrNull { it.id == l?.itemId } ?: throw SpotifyError(0, "NOTHING", "Rien à reprendre.")
        start(item, l!!.episodeUri)
    }

    private fun bookBlocked(p: Playback) = isBook(p) && store.data.meter.leftMs == 0L

    fun skip(forward: Boolean) {
        if (busy) return
        playback = playback?.copy(progressMs = 0, at = System.currentTimeMillis())
        wanted = true; sent = true
        act { guarded { if (forward) spotify.next() else spotify.previous() } }
    }

    fun open(item: Item, episodeUri: String = "") {
        if (busy || (item.kind == Kind.BOOK && store.data.meter.leftMs == 0L)) return
        wanted = true; sent = true; launching = true
        act { start(item, episodeUri) }
    }

    private suspend fun start(item: Item, episodeUri: String) = guarded {
        when (item.kind) {
            Kind.BOOK -> {
                if (store.data.meter.leftMs == 0L) { wanted = null; return@guarded }
                val all = spotify.chapters(item)
                val c = all.firstOrNull { !it.done } ?: all.firstOrNull() ?: throw SpotifyError(0, "EMPTY", "Livre sans chapitre lisible.")
                store.setItem(item.id) { it.copy(chapter = all.indexOf(c) + 1, chapters = all.size) }
                setLast(item, c.uri, item.title, c.title)
                chapterUris = all.map { it.uri }
                launchOn(item.uri, c.uri, if (c.done) 0 else c.resumeMs, chapterUris.dropWhile { it != c.uri })
            }
            Kind.SHOW -> {
                val e = episodes[item.id].orEmpty().let { l -> l.firstOrNull { it.uri == episodeUri } }
                setLast(item, episodeUri, e?.title ?: item.title, item.title, e?.image)
                launchOn(item.uri, episodeUri.ifEmpty { null }, if (e?.done == true) 0 else e?.resumeMs ?: 0)
            }
            else -> { setLast(item, "", item.title, item.sub); launchOn(item.uri, null, 0) }
        }
    }

    private fun setLast(i: Item, uri: String, title: String, sub: String, image: String? = null) =
        store.update { it.copy(last = LastPlay(i.id, uri, title, sub, image ?: i.image)) }

    private suspend fun launchOn(context: String, uri: String?, position: Long, queue: List<String> = listOfNotNull(uri)) {
        var device = target()
        try {
            try { spotify.play(device, context, uri, position) } catch (e: SpotifyError) {
                // Spotify a pu s'arrêter alors que son serveur l'annonce encore.
                if (e.code != 404 || spotify.devices().any { it.id == device }) throw e
                device = wakePhone()
                spotify.play(device, context, uri, position)
            }
        } catch (e: SpotifyError) {
            // La documentation ne promet que albums, artistes et playlists comme contexte.
            if (uri == null || e.code !in listOf(400, 403, 404) || e.reason == "PREMIUM_REQUIRED") throw e
            spotify.play(device, null, null, position, queue)
        }
    }

    fun phone(list: List<Device>): Device? {
        val phones = list.filter { it.type == "Smartphone" || it.type == "Tablet" }
        val names = listOf(Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME).orEmpty(), Build.MODEL)
        return phones.firstOrNull { d -> names.any { it.isNotEmpty() && d.name.contains(it, true) } } ?: phones.singleOrNull()
    }

    private suspend fun target(): String {
        val list = spotify.devices()
        list.firstOrNull { it.id == chosenDevice }?.let { return it.id }
        list.firstOrNull { it.active }?.let { return it.id }
        return phone(list)?.id ?: wakePhone()
    }

    // --- Réveil de Spotify ---

    private val links = mutableListOf<ServiceConnection>()
    /** Comment Spotify s'est réveillé la dernière fois, pour le parent. */
    var lastWake by mutableStateOf(""); private set

    /**
     * Se relie aux services de l'appli Spotify : Android la démarre alors en arrière-plan, sans l'afficher.
     * C'est la liaison qu'utilise le SDK App Remote de Spotify, puis celle des lecteurs de voiture.
     */
    fun linkSpotify() {
        if (links.isNotEmpty() || store.data.tokens == null || !allowed()) return
        for (action in listOf("com.spotify.mobile.appprotocol.action.BIND_PROTOCOL_SERVICE", "android.media.browse.MediaBrowserService")) {
            val link = object : ServiceConnection {
                override fun onServiceConnected(n: ComponentName, b: IBinder) {}
                override fun onServiceDisconnected(n: ComponentName) {}
                override fun onBindingDied(n: ComponentName) = unlinkSpotify()
            }
            val ok = try {
                app.bindService(Intent(action).setPackage(SPOTIFY), link, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
            } catch (e: SecurityException) { false }
            if (ok) links += link else runCatching { app.unbindService(link) }
        }
    }

    fun unlinkSpotify() {
        links.forEach { runCatching { app.unbindService(it) } }
        links.clear()
    }

    private suspend fun waitPhone(tries: Int): Device? {
        repeat(tries) { phone(spotify.devices())?.let { d -> return d }; delay(700) }
        return null
    }

    private suspend fun wakePhone(): String {
        val open = app.packageManager.getLaunchIntentForPackage(SPOTIFY)
            ?: throw SpotifyError(0, "NO_SPOTIFY", "L'appli Spotify n'est pas installée sur ce téléphone.")
        val t = SystemClock.elapsedRealtime()
        fun took() = "en ${(SystemClock.elapsedRealtime() - t + 500) / 1000} s"
        // Une liaison déjà en place peut viser un Spotify figé : on la refait.
        unlinkSpotify(); linkSpotify()
        waitPhone(12)?.let { lastWake = "sans l'ouvrir, ${took()}"; return it.id }
        // Dernier recours : ouvrir Spotify, puis revenir ici.
        app.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val found = waitPhone(10)
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        lastWake = if (found != null) "il a fallu l'ouvrir, ${took()}" else "sans réponse"
        return found?.id ?: throw SpotifyError(0, "NO_DEVICE", "Spotify ne répond pas sur ce téléphone. Est-il connecté au compte de l'enfant ?")
    }

    fun choose(d: Device?) {
        if (busy) return
        picked = d?.id ?: ""
        act {
            val id = d?.id ?: phone(spotify.devices())?.id ?: wakePhone()
            chosenDevice = id
            if (playback != null) spotify.transfer(id)
        }
    }

    /** Appareil audio Bluetooth branché en ce moment, s'il y en a un. */
    fun bluetoothName(): String? = app.getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER) }
        ?.productName?.toString()

    /**
     * Ouvre le sélecteur de sortie d'Android pour la lecture de Spotify. Lui voit les Google Cast,
     * que l'API Web ne donne pas tant qu'ils ne jouent pas. Rend faux si ce téléphone n'en a pas.
     */
    fun openOutputs(activity: Activity): Boolean {
        val dialog = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").setPackage("com.android.systemui").putExtra("package_name", SPOTIFY)
        if (app.packageManager.queryBroadcastReceivers(dialog, 0).isNotEmpty()) { activity.sendBroadcast(dialog); return true }
        val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", SPOTIFY)
        return runCatching { activity.startActivity(panel) }.isSuccess
    }

    fun openSpotify(activity: Activity) { app.packageManager.getLaunchIntentForPackage(SPOTIFY)?.let { activity.startActivity(it) } }

    fun openBluetooth(activity: Activity) = activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    // --- Épisodes ---

    fun loadEpisodes(force: Boolean = false) {
        val shows = store.data.items.filter { it.on && it.kind == Kind.SHOW }
        val missing = shows.any { it.id !in episodes }
        if (store.data.tokens == null || (!force && !missing && SystemClock.elapsedRealtime() - episodesAt < 15 * 60_000)) return
        episodesAt = SystemClock.elapsedRealtime()
        scope.launch {
            shows.forEach { s ->
                try { val l = Feed.visible(spotify.episodes(s)); episodes = episodes + (s.id to l) }
                catch (e: CancellationException) { throw e } catch (e: Exception) { note(e) }
            }
        }
    }

    fun news(): List<Episode> {
        val favs = store.data.items.filter { it.on && it.fav && it.kind == Kind.SHOW }
        return Feed.news(favs.map { episodes[it.id].orEmpty() }, today())
    }

    fun newCount(id: String) = episodes[id].orEmpty().count { Feed.isNew(it, today()) }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val e = ctx.engine
        if (!e.allowed()) GuardService.start(ctx)
        e.scheduleCut()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        ctx.engine.scheduleCut()
        if (!ctx.engine.allowed()) GuardService.start(ctx)
    }
}

/** Reste actif pendant l'écoute (compteur) et hors des horaires (recoupe si quelque chose repart). */
class GuardService : Service() {
    private var job: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val onAudio = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) { soundChanged = true }
    }
    private var soundChanged = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(onAudio, handler)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("guard", "Écoute et horaires", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "guard").setSmallIcon(R.drawable.ic_note).setContentTitle("Mon Poste")
            .setContentText(if (engine.allowed()) "Écoute en cours" else "La musique dort").setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        running = true
        engine.keepPolling()
        if (job?.isActive != true) job = engine.scope.launch { watch() }
        return START_STICKY
    }

    private suspend fun watch() {
        var idle = 0
        var tries = 0
        var checkedAt = 0L
        while (true) {
            if (engine.allowed()) {
                checkedAt = 0; tries = 0
                idle = if (engine.playback?.playing == true) 0 else idle + 1
                if (idle > 60) break // cinq minutes sans lecture
                delay(5000)
            } else {
                idle = 0
                // Une enceinte peut repartir sans bruit sur le téléphone : on revérifie toutes les dix minutes.
                if (checkedAt == 0L || soundChanged || SystemClock.elapsedRealtime() - checkedAt > 600_000) {
                    soundChanged = false
                    if (engine.cut()) { checkedAt = SystemClock.elapsedRealtime(); tries = 0 } else { checkedAt = 0; tries++ }
                }
                delay(if (tries > 12) 60_000 else 3000)
            }
        }
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        job?.cancel()
        if (!engine.uiVisible) engine.unlinkSpotify()
        getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(onAudio)
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false; private set
        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, GuardService::class.java)) }
                .onFailure { Log.w("MonPoste", "Service refusé : $it") }
        }
    }
}
