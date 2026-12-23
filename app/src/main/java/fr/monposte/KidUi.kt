package fr.monposte

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun KidScreen(nav: Nav, s: S, a: Activity) {
    val e = nav.e
    LaunchedEffect(Unit) { e.loadEpisodes() }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when (s) {
                S.News -> News(nav); S.Stories -> Stories(nav); is S.Show -> ShowPage(nav, s.id); S.Books -> Books(nav)
                S.Music -> Music(nav); S.Player -> Player(nav); S.Output -> Output(nav, a); else -> Home(nav)
            }
        }
        if (e.trouble) Row(
            Modifier.fillMaxWidth().background(C.Ink).clickable { e.trouble = false }.padding(20.dp, 14.dp)
                .then(if (s == S.News || s == S.Stories || s is S.Show || s == S.Books || s == S.Music) Modifier else Modifier.navigationBarsPadding())
        ) { T("Ça n’a pas marché. Réessaie, ou demande à un parent.", color = C.White) }
        if (s == S.News || s == S.Stories || s is S.Show || s == S.Books || s == S.Music) Mini(nav)
    }
}

private fun items(e: Engine, vararg shelves: Shelf) = e.store.data.items.filter { it.on && it.shelf in shelves }

@Composable
private fun Head(nav: Nav, title: String, sub: String?, bg: Color, fg: Color) =
    Row(Modifier.fillMaxWidth().background(bg).statusBarsPadding().padding(20.dp, 16.dp, 20.dp, 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        RoundBtn(I.Back, "Retour") { nav.back() }
        Column { T(title, 34, fg, display = true); if (sub != null) T(sub, 18, fg, bold = fg == C.White) }
    }

@Composable
private fun Mini(nav: Nav) {
    val p = nav.e.playback
    Box(Modifier.background(C.Paper).navigationBarsPadding()) {
        if (p == null) return@Box
        Row(Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp).fillMaxWidth().height(76.dp).clip(RoundedCornerShape(20.dp)).background(C.Ink)
            .clickable { nav.go(S.Player) }.padding(horizontal = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Cover(p.image, 54.dp)
            Column(Modifier.weight(1f)) { T(p.title, color = C.White, bold = true, lines = 1); T(p.sub, 15, Color(0xFFC6D0E6), lines = 1) }
            RoundBtn(if (nav.e.playing) I.Pause else I.Play, if (nav.e.playing) "Pause" else "Lecture", 52.dp, C.Sun) { nav.e.toggle() }
        }
    }
}

@Composable
private fun Home(nav: Nav) {
    val e = nav.e
    val d = e.store.data
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(262.dp).background(C.Sky)) {
            Sky(e)
            Column(Modifier.align(Alignment.Center).padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Écoute jusqu’à")
                val cut = e.nextCut()
                T(clock(cut.hour * 60 + cut.minute), 42, display = true)
            }
        }
        Column(Modifier.padding(20.dp, 16.dp, 20.dp, 0.dp), Arrangement.spacedBy(12.dp)) {
            d.last?.takeIf { l -> d.items.any { it.id == l.itemId && it.on } }?.let { l ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.White).clickable { nav.go(S.Player) }.padding(14.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Cover(l.image, 84.dp)
                    Column(Modifier.weight(1f)) { T("Continuer", 16, C.Grey); T(l.title, 21, display = true, lines = 2); T(l.sub, 16, C.Grey, lines = 1) }
                    val playing = e.playing
                    RoundBtn(if (playing) I.Pause else I.Play, if (playing) "Pause" else "Lecture", 58.dp, C.Coral, C.White) { e.toggle() }
                }
            }
            val n = e.news().size
            Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(22.dp)).background(C.Coral).clickable { nav.go(S.News) }.padding(horizontal = 18.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                T("Nouveautés", 23, C.White, display = true, modifier = Modifier.weight(1f))
                if (n > 0) Box(Modifier.defaultMinSize(36.dp, 36.dp).clip(CircleShape).background(C.White).padding(horizontal = 8.dp), Alignment.Center) { T("$n", 19, bold = true) }
                Ic(I.Right, 24.dp, C.White)
            }
            Row(Modifier.height(300.dp), Arrangement.spacedBy(14.dp)) {
                Tile("Histoires", C.Sun, C.Ink, items(e, Shelf.STORY).firstOrNull()?.image, 128.dp, Modifier.weight(1f).fillMaxHeight()) { nav.go(S.Stories) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(14.dp)) {
                    Tile("Livres\naudio", C.Blue, C.White, items(e, Shelf.BOOK).firstOrNull()?.image, 60.dp, Modifier.weight(1f).fillMaxWidth()) { nav.go(S.Books) }
                    Tile("Musique", C.Ink, C.White, items(e, Shelf.PLAYLIST, Shelf.ARTIST).firstOrNull()?.image, 60.dp, Modifier.weight(1f).fillMaxWidth()) { nav.go(S.Music) }
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally).height(48.dp).clip(CircleShape).clickable { nav.go(S.Pin(S.Board)) }.padding(horizontal = 18.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic(I.Lock, 20.dp, C.Grey); T("Coin des parents", 16, C.Grey) }
            Spacer(Modifier.navigationBarsPadding().height(8.dp))
        }
    }
}

@Composable
private fun Tile(label: String, bg: Color, fg: Color, image: String?, art: Dp, m: Modifier, onClick: () -> Unit) =
    Box(m.clip(RoundedCornerShape(22.dp)).background(bg).clickable(role = Role.Button, onClick = onClick)) {
        if (image != null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 14.dp)) { Cover(image, art) }
        T(label, 23, fg, display = true, modifier = Modifier.padding(18.dp, 14.dp))
    }

/** Le soleil avance avec la journée d'écoute. */
@Composable
private fun Sky(e: Engine) {
    var f by remember { mutableFloatStateOf(0.5f) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = e.now(); val h = e.store.data.schedule.of(now.toLocalDate())
            f = ((now.hour * 60 + now.minute - h.open).toFloat() / (h.close - h.open)).coerceIn(0f, 1f)
            delay(20_000)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val k = size.width / 390f; val top = size.height - 250 * k
        val rect = Offset(40 * k, 65 * k + top) to Size(310 * k, 280 * k)
        drawArc(C.Sun, 180f, 180f * f, false, rect.first, rect.second, style = Stroke(6 * k, cap = StrokeCap.Round))
        drawArc(C.White, 180f + 180f * f, 180f * (1 - f), false, rect.first, rect.second,
            style = Stroke(6 * k, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 13 * k))))
        drawCircle(C.Sun, 23 * k, Offset((195 - 155 * cos(PI * f).toFloat()) * k, (205 - 140 * sin(PI * f).toFloat()) * k + top))
        fun hill(y: Float, a: Float, b: Float, c: Color) = drawPath(Path().apply {
            moveTo(0f, y * k + top); quadraticTo(95 * k, (y - a) * k + top, 200 * k, (y - 6) * k + top)
            quadraticTo(300 * k, (y + b) * k + top, size.width, (y - 14) * k + top); lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }, c)
        hill(214f, 30f, 14f, Color(0xFF5BA98F)); hill(234f, 20f, 10f, Color(0xFF2F7A64))
    }
}

@Composable
private fun Empty(text: String) = T(text, 19, C.Grey, modifier = Modifier.fillMaxWidth().padding(28.dp, 40.dp), align = TextAlign.Center)

@Composable
private fun Stories(nav: Nav) = Column {
    val e = nav.e; val list = items(e, Shelf.STORY)
    Head(nav, "Histoires", "Choisies pour toi", C.Sun, C.Ink)
    if (list.isEmpty()) Empty("Pas encore d’histoire ici. Demande à un parent d’en ajouter.")
    CoverGrid(list, { if (it.kind == Kind.SHOW) nav.go(S.Show(it.id)) else { e.open(it); nav.go(S.Player) } }) { i ->
        val n = e.newCount(i.id)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (i.fav) Ic(I.Heart, 22.dp, C.Coral)
            if (n > 0) Pill(if (n == 1) "1 nouveau" else "$n nouveaux") else T(i.sub, 15, C.Grey, lines = 1)
        }
    }
}

@Composable
private fun Pill(t: String) = Box(Modifier.clip(CircleShape).background(C.Coral).padding(10.dp, 2.dp)) { T(t, 15, C.White, bold = true, lines = 1) }

@Composable
private fun Music(nav: Nav) = Column {
    val list = items(nav.e, Shelf.PLAYLIST, Shelf.ARTIST)
    Head(nav, "Musique", "Playlists et artistes", C.Ink, C.White)
    if (list.isEmpty()) Empty("Pas encore de musique ici. Demande à un parent d’en ajouter.")
    CoverGrid(list, { nav.e.open(it); nav.go(S.Player) }) { T(it.sub, 15, C.Grey, lines = 1) }
}

@Composable
private fun CoverGrid(list: List<Item>, onClick: (Item) -> Unit, under: @Composable (Item) -> Unit) =
    LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(20.dp, 22.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(list, key = { it.id }) { i ->
            Column(Modifier.clickable { onClick(i) }, Arrangement.spacedBy(5.dp)) {
                Cover(i.image); Spacer(Modifier.height(1.dp)); T(i.title, 18, bold = true, lines = 2); under(i)
            }
        }
    }

@Composable
private fun EpisodeRow(nav: Nav, ep: Episode, over: String, meta: String, tag: Boolean, art: Dp) {
    val e = nav.e
    Row(Modifier.fillMaxWidth().clickable { e.store.data.items.firstOrNull { it.id == ep.showId }?.let { e.open(it, ep.uri); nav.go(S.Player) } },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Cover(ep.image, art)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            T(over, 15, C.Grey, lines = 1); T(ep.title, 18, bold = true, lines = 3)
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { if (tag) Pill("Nouveau"); T(meta, 15, C.Grey) }
        }
        if (ep.done) RoundBtn(I.Check, "Déjà écouté, réécouter", 48.dp, C.Line, icon = 26.dp) { e.store.data.items.firstOrNull { it.id == ep.showId }?.let { e.open(it, ep.uri); nav.go(S.Player) } }
        else Box(Modifier.size(48.dp).clip(CircleShape).background(C.Coral), Alignment.Center) { Ic(I.Play, 26.dp, C.White) }
    }
}

@Composable
private fun ShowPage(nav: Nav, id: String) = Column {
    val e = nav.e
    val show = e.store.data.items.firstOrNull { it.id == id && it.on } ?: return@Column Empty("Cette série n’est plus là.")
    val eps = e.episodes[id]
    Column(Modifier.fillMaxWidth().background(Color(0xFF251C45)).statusBarsPadding().padding(20.dp, 16.dp, 20.dp, 20.dp), Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            RoundBtn(I.Back, "Retour") { nav.back() }
            Row(Modifier.height(52.dp).clip(CircleShape).background(C.White).clickable { e.store.setItem(id) { it.copy(fav = !it.fav) } }.padding(horizontal = 18.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ic(if (show.fav) I.Heart else I.HeartOff, 26.dp, C.Coral); T(if (show.fav) "Favori" else "Mettre en favori", bold = true) }
        }
        Row(Modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Cover(show.image, 116.dp); T(show.title, 25, C.White, display = true, lines = 4) }
    }
    when {
        eps == null -> Empty("Je cherche les épisodes…")
        eps.isEmpty() -> Empty("Pas d’épisode à écouter pour l’instant.")
        else -> LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(eps, key = { it.id }) { EpisodeRow(nav, it, frDate(it.date), hm(it.durationMs), Feed.isNew(it, e.today()), 64.dp) }
        }
    }
}

@Composable
private fun News(nav: Nav) = Column {
    val e = nav.e; val list = e.news()
    Head(nav, "Nouveautés", "Dans tes séries favorites", C.Coral, C.White)
    if (list.isEmpty()) Empty(if (e.store.data.items.none { it.fav && it.on }) "Mets un cœur sur une série pour voir ses nouveaux épisodes ici." else "Tu as tout écouté !")
    LazyColumn(contentPadding = PaddingValues(20.dp, 22.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(list, key = { it.id }) { EpisodeRow(nav, it, it.showTitle, "${hm(it.durationMs)}, ${frDate(it.date)}", false, 84.dp) }
    }
}

@Composable
private fun Books(nav: Nav) = Column {
    val e = nav.e; val m = e.store.data.meter; val list = items(e, Shelf.BOOK); val none = m.leftMs == 0L
    LaunchedEffect(Unit) { e.rollMeter() }
    Column(Modifier.fillMaxWidth().background(C.Blue).statusBarsPadding().padding(20.dp, 16.dp, 20.dp, 22.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { RoundBtn(I.Back, "Retour") { nav.back() }; T("Livres audio", 34, C.White, display = true) }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            T(if (none) "0 h" else hm(m.leftMs), 56, C.White, display = true)
            T(if (none) "c’est fini pour l’instant" else "à écouter", 19, C.White, modifier = Modifier.padding(bottom = 9.dp))
        }
        val hours = ((m.includedMin + 59) / 60).coerceIn(1, 24)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            repeat(hours) { i ->
                val f = (m.leftMs / 3_600_000f * hours * 60 / m.includedMin - i).coerceIn(0f, 1f)
                Box(Modifier.weight(1f).height(26.dp).clip(RoundedCornerShape(5.dp)).background(C.White.copy(alpha = .22f))) { Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(C.Sun)) }
            }
        }
        if (m.nextReset.isNotEmpty()) {
            val days = Rules.daysUntil(e.today(), java.time.LocalDate.parse(m.nextReset))
            T("Nouvelles heures le ${frDate(m.nextReset)},\n${if (days <= 1) "demain" else "dans $days jours"}", 18, C.White, bold = true)
        }
    }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (none) item {
            Card(pad = 16.dp, gap = 12.dp) {
                T("En attendant, tu peux écouter", 18, bold = true)
                Row(Modifier, Arrangement.spacedBy(10.dp)) {
                    Btn("Histoires", Modifier.weight(1f), C.Sun, C.Ink, height = 54.dp) { nav.go(S.Stories) }
                    Btn("Musique", Modifier.weight(1f), C.Ink, height = 54.dp) { nav.go(S.Music) }
                }
            }
        }
        if (list.isEmpty()) item { Empty("Pas encore de livre ici. Demande à un parent d’en ajouter.") }
        items(list, key = { it.id }) { b ->
            Row(Modifier.fillMaxWidth().alpha(if (none) .55f else 1f).clickable(enabled = !none) { e.open(b); nav.go(S.Player) }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Cover(b.image, 80.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                    T(b.title, 19, bold = true, lines = 2)
                    T(if (b.chapter > 0) "Chapitre ${b.chapter} sur ${b.chapters}" else "Pas encore commencé", 15, C.Grey)
                    if (b.chapter > 0) Bar(b.chapter / b.chapters.coerceAtLeast(1).toFloat())
                }
            }
        }
    }
}

@Composable
private fun Player(nav: Nav) {
    val e = nav.e; val p = e.playback; val l = e.store.data.last
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    // Pendant le lancement, Spotify annonce encore l'ancien titre.
    val fromLast = l != null && (p == null || e.launching)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp, 16.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            RoundBtn(I.Back, "Retour") { nav.back() }
            val here = p == null || p.deviceName.isEmpty() || p.onPhone
            Row(Modifier.widthIn(max = 240.dp).height(52.dp).clip(CircleShape).background(C.White).clickable { nav.go(S.Output) }.padding(horizontal = 18.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                val bt = if (here) e.bluetoothName() else null
                Ic(if (bt != null) I.Head else if (here) I.Phone else I.Speaker)
                T(bt ?: if (here) "Ce téléphone" else p!!.deviceName, bold = true, lines = 1)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).padding(vertical = 18.dp), Alignment.Center) {
            Cover(if (fromLast) l!!.image else p?.image.orEmpty(), minOf(maxWidth, maxHeight, 330.dp))
        }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            T(if (fromLast) l!!.title else p?.title ?: "Rien à écouter", 30, display = true, lines = 2)
            T(if (fromLast) l!!.sub else p?.sub.orEmpty(), 19, C.Grey, lines = 1)
        }
        val pos = if (e.launching) 0 else p?.position(now) ?: 0; val dur = p?.durationMs ?: 0
        Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), Arrangement.spacedBy(8.dp)) {
            Bar(if (dur > 0) pos / dur.toFloat() else 0f, C.Coral, 14.dp)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T(if (e.launching) "Un instant…" else hm(pos), 16, C.Grey); if (dur > 0 && !e.launching) T("encore ${hm(dur - pos)}", 16, C.Grey) }
        }
        Row(Modifier, Arrangement.spacedBy(26.dp), Alignment.CenterVertically) {
            RoundBtn(I.Prev, "Précédent", 72.dp) { e.skip(false) }
            val playing = e.playing
            RoundBtn(if (playing) I.Pause else I.Play, if (playing) "Pause" else "Lecture", 108.dp, C.Coral, C.White) { e.toggle() }
            RoundBtn(I.Next, "Suivant", 72.dp) { e.skip(true) }
        }
        T("Écouté sur Spotify", 15, C.Grey, modifier = Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun Output(nav: Nav, a: Activity) {
    val e = nav.e
    var list by remember { mutableStateOf<List<Device>?>(null) }
    var bt by remember { mutableStateOf(e.bluetoothName()) }
    LaunchedEffect(Unit) { while (true) { runCatching { e.spotify.devices() }.onSuccess { list = it }; bt = e.bluetoothName(); delay(5000) } }
    val phone = e.phone(list.orEmpty())
    val away = (e.picked ?: e.playback?.deviceId)?.takeIf { id -> id.isNotEmpty() && id != phone?.id && list.orEmpty().any { it.id == id } }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp, 16.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(bottom = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { RoundBtn(I.Back, "Retour") { nav.back() }; T("Où veux-tu écouter ?", 27, display = true) }
        OutRow(if (bt != null) I.Head else I.Phone, bt ?: "Ce téléphone", if (bt != null) "Bluetooth" else "Haut-parleur", away == null) { e.choose(null) }
        list.orEmpty().filter { it.id != phone?.id }.forEach { d -> OutRow(I.Speaker, d.name, "Spotify Connect", away == d.id) { e.choose(d) } }
        if (list == null) T("Je cherche les enceintes…", 16, C.Grey)
        OutRow(I.Speaker, "Autres enceintes", "Google Cast et appareils proches", false) { if (!e.openOutputs(a)) e.openSpotify(a) }
        OutRow(I.Plus, "Casque ou enceinte Bluetooth", "Choisir ou changer", false) { e.openBluetooth(a) }
    }
}

@Composable
private fun OutRow(i: I, title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val fg = if (on) C.White else C.Ink
    Row(Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(20.dp)).background(if (on) C.Ink else C.White).clickable(role = Role.Button, onClick = onClick).padding(20.dp, 14.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Ic(i, 34.dp, fg); Column(Modifier.weight(1f)) { T(title, 20, fg, bold = true, lines = 2); T(sub, 16, fg) }; if (on) Ic(I.Check, 32.dp, fg)
    }
}

@Composable
fun NightScreen(nav: Nav) = Box(Modifier.fillMaxSize().background(C.Night)) {
    Canvas(Modifier.fillMaxSize()) {
        val k = size.width / 390f; val h = size.height / k
        listOf(50 to 80, 110 to 150, 330 to 90, 350 to 220, 70 to 260, 250 to 60, 300 to 330, 30 to 360).forEach { (x, y) -> drawCircle(C.White, 2.2f * k, Offset(x * k, y * k)) }
        drawCircle(Color(0xFFF6E3A8), 84 * k, Offset(195 * k, 222 * k))
        listOf(Triple(168, 196, 13), Triple(222, 246, 19), Triple(224, 184, 8)).forEach { (x, y, r) -> drawCircle(Color(0xFFE3CB85), r * k, Offset(x * k, y * k)) }
        fun wave(y: Float, c: Color) = drawPath(Path().apply { moveTo(0f, y * k); quadraticTo(100 * k, (y - 40) * k, 200 * k, (y - 10) * k); quadraticTo(290 * k, (y + 18) * k, 390 * k, (y - 24) * k); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, c)
        wave(h - 184, Color(0xFF1E2A57)); wave(h - 130, Color(0xFF0C1129))
    }
    val open = nav.e.nextOpen(); val today = open.toLocalDate() == nav.e.today()
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(28.dp, 0.dp, 28.dp, 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints { Spacer(Modifier.height(maxWidth * 1.05f)) }
        T("La musique dort", 40, C.White, display = true, align = TextAlign.Center)
        T("Elle se réveille ${if (today) "tout à l’heure" else "demain"}\nà ${clock(open.hour * 60 + open.minute)}", 21, C.White, align = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
        Spacer(Modifier.weight(1f))
        Row(Modifier.height(54.dp).clip(CircleShape).border(2.dp, Color(0xFF7C89B8), CircleShape).clickable { nav.go(S.Pin(S.Grant)) }.padding(horizontal = 22.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Ic(I.Lock, 22.dp, C.White); T("Demander à un parent", color = C.White)
        }
    }
}
