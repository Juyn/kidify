package fr.monposte

import android.app.*
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaRouter2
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

/** Lecture, horaires et compteur. Tout passe par ici, écran allumé ou non. */
class Engine(private val app: App) {
    val store = Store(app)
    val spotify = Spotify(store)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var playback by mutableStateOf<Playback?>(null); private set
    var busy by mutableStateOf(false); private set
    /** Message court pour l'enfant ; le détail reste côté parent. */
    var trouble by mutableStateOf(false)
    var lastError by mutableStateOf(""); private set
    var episodes by mutableStateOf<Map<String, List<Episode>>>(emptyMap()); private set
    var uiVisible = false
        set(v) { field = v; if (v) startPolling() }

    private var poller: Job? = null
    private var lastTick = 0L
    private var episodesAt = 0L
    /** Appareil choisi dans l'app, tant qu'elle tourne. */
    private var chosenDevice = ""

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
        val audio = app.getSystemService(AudioManager::class.java)
        if (audio.isMusicActive) {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
        if (store.data.tokens == null) return true
        return try {
            if (spotify.playback()?.playing == true) { spotify.pause(); delay(1500) }
            playback = spotify.playback()
            playback?.playing != true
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

    suspend fun refresh() {
        rollMeter()
        if (store.data.tokens == null) return
        try {
            val before = playback
            playback = spotify.playback()
            meter(before, playback)
            playback?.let { remember(it) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { note(e) }
    }

    /** Ajoute le temps réel écoulé quand un livre jouait au relevé précédent. */
    private fun meter(before: Playback?, after: Playback?) {
        val t = SystemClock.elapsedRealtime()
        val gap = if (lastTick == 0L) 0 else t - lastTick
        lastTick = t
        val bookPlaying = before?.playing == true && isBook(before) && after != null && isBook(after)
        if (bookPlaying && gap in 1..60_000) store.update { it.copy(meter = it.meter.plus(gap)) }
    }

    private fun isBook(p: Playback): Boolean {
        val books = store.data.items.filter { it.kind == Kind.BOOK }
        return books.any { it.uri == p.contextUri || (store.data.last?.itemId == it.id && store.data.last?.episodeUri == p.itemUri) }
    }

    private fun remember(p: Playback) {
        if (!p.playing) return
        val d = store.data
        val item = d.items.firstOrNull { it.uri == p.contextUri }
            ?: d.items.firstOrNull { it.id == d.last?.itemId && d.last.episodeUri == p.itemUri } ?: return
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

    fun act(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true; trouble = false
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { note(e); trouble = true } finally { busy = false }
        }
    }

    // --- Lecture ---

    private suspend fun guarded(block: suspend () -> Unit) {
        if (!allowed()) return
        GuardService.start(app)
        block()
        delay(700)
        refresh()
    }

    fun toggle() = act {
        val p = playback
        if (p?.playing == true) { spotify.pause(); playback = p.copy(playing = false, progressMs = p.position(System.currentTimeMillis())) ; delay(500); refresh() }
        else if (p != null && p.deviceId.isNotEmpty() && !bookBlocked(p)) guarded { spotify.resume() }
        else store.data.last?.let { l -> store.data.items.firstOrNull { it.id == l.itemId }?.let { start(it, l.episodeUri) } }
    }

    private fun bookBlocked(p: Playback) = isBook(p) && store.data.meter.leftMs == 0L

    fun skip(forward: Boolean) = act { guarded { if (forward) spotify.next() else spotify.previous() } }

    fun open(item: Item, episodeUri: String = "") = act { start(item, episodeUri) }

    private suspend fun start(item: Item, episodeUri: String) = guarded {
        when (item.kind) {
            Kind.BOOK -> {
                if (store.data.meter.leftMs == 0L) return@guarded
                val all = spotify.chapters(item)
                val c = all.firstOrNull { !it.done } ?: all.firstOrNull() ?: throw SpotifyError(0, "EMPTY", "Livre sans chapitre lisible.")
                store.setItem(item.id) { it.copy(chapter = all.indexOf(c) + 1, chapters = all.size) }
                setLast(item, c.uri, item.title, c.title)
                launchOn(item.uri, c.uri, if (c.done) 0 else c.resumeMs)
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

    private suspend fun launchOn(context: String, uri: String?, position: Long) {
        val device = target()
        try { spotify.play(device, context, uri, position) } catch (e: SpotifyError) {
            // La documentation ne promet que albums, artistes et playlists comme contexte.
            if (uri == null || e.code !in listOf(400, 403, 404) || e.reason == "PREMIUM_REQUIRED") throw e
            spotify.play(device, null, uri, position)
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

    /** Spotify n'apparaît comme appareil qu'une fois lancé : on l'ouvre, puis on revient dans l'app. */
    private suspend fun wakePhone(): String {
        val open = app.packageManager.getLaunchIntentForPackage("com.spotify.music")
            ?: throw SpotifyError(0, "NO_SPOTIFY", "L'appli Spotify n'est pas installée sur ce téléphone.")
        app.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        var found: Device? = null
        for (i in 1..8) { delay(1000); found = phone(spotify.devices()); if (found != null) break }
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        return found?.id ?: throw SpotifyError(0, "NO_DEVICE", "Spotify ne répond pas sur ce téléphone. Est-il connecté au compte de l'enfant ?")
    }

    fun choose(d: Device?) = act {
        val id = d?.id ?: phone(spotify.devices())?.id ?: wakePhone()
        chosenDevice = id
        if (playback != null) { spotify.transfer(id); delay(900); refresh() }
    }

    /** Appareil audio Bluetooth branché en ce moment, s'il y en a un. */
    fun bluetoothName(): String? = app.getSystemService(AudioManager::class.java)
        .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) || (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER) }
        ?.productName?.toString()

    /** Ouvre le sélecteur de sortie d'Android ; à défaut, les réglages Bluetooth. */
    fun openBluetooth(activity: Activity) {
        if (BluetoothAdapter.getDefaultAdapter()?.isEnabled == true) {
            if (Build.VERSION.SDK_INT >= 34 && MediaRouter2.getInstance(activity).showSystemOutputSwitcher()) return
            if (Build.VERSION.SDK_INT == 30) {
                val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                    .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", "com.spotify.music")
                if (runCatching { activity.startActivity(panel) }.isSuccess) return
            }
        }
        activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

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
