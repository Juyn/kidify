package fr.monposte

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun AdultScreen(nav: Nav, s: S.Adult, a: Activity) = Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp)) {
    when (s) {
        S.Board -> Board(nav, a); S.Contents -> Contents(nav); is S.Add -> Add(nav, s.link); S.Times -> Times(nav)
        S.Meter -> MeterPage(nav); S.Account -> Account(nav, a); S.Code -> CodePage(nav, a); S.Grant -> Grant(nav)
    }
}

@Composable
private fun Top(nav: Nav, title: String) = Row(Modifier.padding(top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    RoundBtn(I.Back, "Retour") { nav.back() }; T(title, 27, display = true)
}

// --- Code ---

@Composable
private fun Keypad(value: String, onChange: (String) -> Unit, bio: (() -> Unit)?) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
        repeat(4) { Box(Modifier.size(18.dp).clip(CircleShape).background(if (it < value.length) C.Ink else Color.Transparent).border(2.dp, C.Ink, CircleShape)) }
    }
    listOf("123", "456", "789", "f0e").forEach { row ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            row.forEach { k ->
                val m = Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(18.dp))
                when (k) {
                    'f' -> if (bio != null) Box(m.clickable(onClick = bio).semantics { contentDescription = "Empreinte ou visage" }, Alignment.Center) { Ic(I.Finger, 36.dp, C.Blue) } else Spacer(m)
                    'e' -> Box(m.clickable { onChange(value.dropLast(1)) }.semantics { contentDescription = "Effacer" }, Alignment.Center) { Ic(I.Erase, 30.dp) }
                    else -> Box(m.background(C.Paper).clickable { if (value.length < 4) onChange(value + k) }, Alignment.Center) { T("$k", 30, display = true) }
                }
            }
        }
    }
}

private fun canBio(ctx: Context) = ctx.getSystemService(BiometricManager::class.java)
    .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

@SuppressLint("MissingPermission")
private fun askBio(a: Activity, ok: () -> Unit) = BiometricPrompt.Builder(a).setTitle("Coin des parents")
    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
    .setNegativeButton("Utiliser le code", a.mainExecutor) { _, _ -> }.build()
    .authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = ok()
    })

@Composable
fun PinScreen(nav: Nav, then: S, a: Activity) {
    val st = nav.e.store
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(st.blockedFor()) }
    val enter = { nav.back(); nav.go(then) }
    val bio = st.data.biometric && canBio(a)
    LaunchedEffect(Unit) { if (bio) askBio(a, enter); while (true) { wait = st.blockedFor(); delay(500) } }
    LaunchedEffect(pin) {
        if (pin.length == 4) { delay(120); if (st.checkPin(pin)) enter() else { wrong = true; pin = "" } } else if (pin.isNotEmpty()) wrong = false
    }
    Column(Modifier.fillMaxSize().background(C.White).statusBarsPadding().navigationBarsPadding().padding(20.dp, 16.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
        RoundBtn(I.Back, "Retour", bg = C.Paper) { nav.back() }
        Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp)) {
            T("Code parent", 32, display = true)
            T(when {
                wait > 0 -> "Trop d’essais. Réessayez dans ${wait / 1000 + 1} s."
                wrong -> "Ce n’est pas le bon code."
                then == S.Grant -> "Pour autoriser l’écoute ce soir"
                else -> "Pour gérer les contenus et les horaires"
            }, color = if (wrong || wait > 0) C.Coral else C.Grey)
            Keypad(pin, { if (wait == 0L) pin = it }, if (bio) ({ askBio(a, enter) }) else null)
        }
    }
}

@Composable
private fun NewPin(title: String, sub: String, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    LaunchedEffect(pin) {
        if (pin.length < 4) return@LaunchedEffect
        delay(150)
        if (first.isEmpty()) { first = pin; bad = false } else if (first == pin) onDone(pin) else { first = ""; bad = true }
        pin = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        T(if (first.isEmpty()) title else "Encore une fois", 32, display = true)
        T(if (bad) "Les deux codes sont différents. Recommencez." else if (first.isEmpty()) sub else "Tapez le même code pour confirmer.", color = if (bad) C.Coral else C.Grey)
        Keypad(pin, { pin = it }, null)
    }
}

@Composable
fun SetupScreen(nav: Nav, a: Activity) {
    val st = nav.e.store
    var offer by remember { mutableStateOf(false) }
    val done = { nav.reset(S.Home, S.Board, S.Account) }
    Column(Modifier.fillMaxSize().background(C.White).statusBarsPadding().navigationBarsPadding().padding(32.dp, 48.dp, 32.dp, 24.dp).verticalScroll(rememberScrollState())) {
        if (!offer) NewPin("Choisissez un code parent", "Il protège les réglages et l’écoute en dehors des horaires.") { st.setPin(it); if (canBio(a)) offer = true else done() }
        else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Ic(I.Finger, 64.dp, C.Blue)
            T("Ouvrir aussi avec l’empreinte ou le visage ?", 32, display = true)
            T("Toute empreinte enregistrée sur ce téléphone ouvrira le coin des parents, même celle de votre enfant.", color = C.Grey)
            Btn("Activer", Modifier.fillMaxWidth()) { askBio(a) { st.update { it.copy(biometric = true) }; done() } }
            Btn("Garder le code seul", Modifier.fillMaxWidth(), C.Paper, C.Ink) { done() }
        }
    }
}

// --- Tableau de bord ---

@Composable
private fun Entry(i: I, t: String, s: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Ic(i, 26.dp, C.Blue); Column(Modifier.weight(1f)) { T(t, bold = true); T(s, 15, C.Grey) }; Ic(I.Right, 20.dp, C.Grey)
}

@Composable
private fun Board(nav: Nav, a: Activity) {
    val e = nav.e; val d = e.store.data
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    val notif = if (Build.VERSION.SDK_INT >= 33) remember(tick) { a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == 0 } else true
    val battery = remember(tick) { a.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(a.packageName) }
    val exact = remember(tick) { e.canBeExact() }
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        T("Coin des parents", 29, display = true); Btn("Quitter", bg = C.Ink, radius = 14.dp, height = 48.dp, size = 16) { nav.home() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        if (d.tokens == null) Card { T("Spotify n’est pas connecté", bold = true); Btn("Connecter Spotify", Modifier.fillMaxWidth()) { nav.go(S.Account) } }
        if (!exact || !battery || !notif) Card {
            T("Pour couper à l’heure exacte", bold = true)
            T("Android doit laisser l’app travailler écran éteint.", 16, C.Grey)
            Btn("Autoriser", Modifier.fillMaxWidth(), height = 50.dp) {
                @SuppressLint("BatteryLife", "InlinedApi")
                when {
                    !exact -> a.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${a.packageName}")))
                    !battery -> a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}")))
                    else -> a.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }
            }
        }
        Card {
            val p = e.playback
            if (p != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T((if (e.playing) "En cours, " else "En pause, ") + p.deviceName, 15, C.Grey, lines = 1); T(p.title, 18, bold = true, lines = 2) }
                Btn(if (e.playing) "Couper" else "Reprendre", bg = C.Coral, radius = 14.dp, height = 48.dp, size = 16) { e.toggle() }
            } else T("Rien en cours", color = C.Grey)
            Box(Modifier.fillMaxWidth().height(1.dp).background(C.Line))
            val cut = e.nextCut()
            T(if (e.allowed()) "Coupure automatique à ${clock(cut.hour * 60 + cut.minute)}" else "Lecture coupée jusqu’à ${e.nextOpen().let { clock(it.hour * 60 + it.minute) }}", 16)
            if (!e.allowed()) Btn("Autoriser l’écoute", Modifier.fillMaxWidth(), height = 50.dp) { nav.go(S.Grant) }
        }
        Card {
            val m = d.meter
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T("Livres audio", bold = true); T("${hm(m.leftMs)} sur ${hm(m.includedMin * 60_000L)}", 16) }
            Bar(m.leftMs / (m.includedMin * 60_000f), h = 10.dp)
            if (m.nextReset.isNotEmpty()) T("Remise à zéro le ${frDate(m.nextReset)}, dans ${Rules.daysUntil(e.today(), java.time.LocalDate.parse(m.nextReset))} j", 15, C.Grey)
        }
        Card(pad = 0.dp, gap = 0.dp) {
            fun n(vararg s: Shelf) = d.items.count { it.on && it.shelf in s }
            Entry(I.Star, "Contenus autorisés", "${n(Shelf.STORY)} histoires, ${n(Shelf.BOOK)} livres, ${n(Shelf.PLAYLIST, Shelf.ARTIST)} en musique") { nav.go(S.Contents) }
            Entry(I.Clock, "Horaires d’écoute", "${clock(d.schedule.week.open)} à ${clock(d.schedule.week.close)}") { nav.go(S.Times) }
            Entry(I.Book, "Compteur de livres audio", "${hm(d.meter.includedMin * 60_000L)} par mois") { nav.go(S.Meter) }
            Entry(I.Link, "Compte Spotify", if (d.tokens != null) "Connecté : ${d.account}" else "Non connecté") { nav.go(S.Account) }
            Entry(I.Lock, "Code et empreinte", if (d.biometric) "Empreinte activée" else "Code seul") { nav.go(S.Code) }
        }
        if (e.lastError.isNotEmpty()) T("Dernier souci : ${e.lastError}", 15, C.Grey)
        Spacer(Modifier.height(12.dp))
    }
}

// --- Contenus ---

@Composable
private fun Tabs(on: Shelf, pick: (Shelf) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
    Shelf.entries.forEach { s ->
        Box(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(14.dp)).background(if (s == on) C.Ink else C.White).clickable(role = Role.Tab) { pick(s) }, Alignment.Center) {
            T(s.label, 15, if (s == on) C.White else C.Ink, bold = true, lines = 1)
        }
    }
}

@Composable
private fun Toggle(on: Boolean, label: String, tap: () -> Unit) = Box(Modifier.size(60.dp, 44.dp).clickable(role = Role.Switch, onClick = tap).semantics { contentDescription = label }, Alignment.Center) {
    Box(Modifier.size(58.dp, 34.dp).clip(CircleShape).background(if (on) C.Blue else Color(0xFF7A869C)).padding(4.dp)) {
        Box(Modifier.size(26.dp).align(if (on) Alignment.CenterEnd else Alignment.CenterStart).clip(CircleShape).background(C.White))
    }
}

@Composable
private fun Row2(i: Item, right: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().background(C.White).padding(14.dp, 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Cover(i.image, 56.dp); Column(Modifier.weight(1f)) { T(i.title, bold = true, lines = 2); T(i.sub, 15, C.Grey, lines = 1) }; right()
}

@Composable
private fun ColumnScope.Contents(nav: Nav) {
    val st = nav.e.store
    var tab by remember { mutableStateOf(Shelf.STORY) }
    Top(nav, "Contenus autorisés")
    Tabs(tab) { tab = it }
    val list = st.data.items.filter { it.shelf == tab }
    LazyColumn(Modifier.weight(1f).padding(vertical = 14.dp).clip(RoundedCornerShape(18.dp)), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        items(list, key = { it.id }) { i ->
            Row2(i) {
                Toggle(i.on, "Autoriser ${i.title}") { st.setItem(i.id) { it.copy(on = !it.on) } }
                if (!i.on) RoundBtn(I.Trash, "Supprimer ${i.title}", 44.dp, C.Paper) { st.remove(i.id) }
            }
        }
        item { T(if (list.isEmpty()) "Rien ici pour l’instant." else "Un contenu désactivé disparaît côté enfant. Vous pouvez alors aussi le supprimer.", 15, C.Grey, modifier = Modifier.padding(4.dp, 12.dp)) }
    }
    Btn("Ajouter un contenu", Modifier.fillMaxWidth().padding(bottom = 0.dp), icon = I.Plus) { nav.go(S.Add()) }
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun Field(value: String, hint: String, onChange: (String) -> Unit, icon: I? = null, onDone: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(C.White).border(2.dp, C.Blue, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (icon != null) Ic(icon, 24.dp, C.Blue)
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T(hint, color = C.Grey, lines = 1)
            BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true, textStyle = TextStyle(C.Ink, 17.sp),
                keyboardOptions = KeyboardOptions(imeAction = if (icon == I.Search) ImeAction.Search else ImeAction.Done), keyboardActions = KeyboardActions({ onDone() }, onSearch = { onDone() }))
        }
    }

@Composable
private fun ColumnScope.Add(nav: Nav, link: String?) {
    val e = nav.e
    var tab by remember { mutableStateOf(Shelf.STORY) }
    var q by remember { mutableStateOf("") }
    var res by remember { mutableStateOf<List<Item>>(emptyList()) }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(q, tab) {
        if (link != null && q.isEmpty()) {
            val l = parseSpotifyLink(link) ?: run { msg = "Ce lien ne mène pas à un contenu Spotify."; return@LaunchedEffect }
            msg = "Chargement…"
            try { res = listOf(e.spotify.fromLink(l.first, l.second)); msg = "" } catch (x: SpotifyError) { msg = x.message.orEmpty() } catch (x: java.io.IOException) { msg = "Pas de réseau." }
            return@LaunchedEffect
        }
        if (q.trim().length < 2) { res = emptyList(); msg = ""; return@LaunchedEffect }
        delay(600)
        try { res = e.spotify.search(q.trim(), tab); msg = if (res.isEmpty()) "Aucun résultat." else "" }
        catch (x: SpotifyError) { res = emptyList(); msg = x.message.orEmpty() } catch (x: java.io.IOException) { msg = "Pas de réseau." }
    }
    Top(nav, "Ajouter un contenu")
    Field(q, "Rechercher sur Spotify", { q = it }, I.Search)
    Spacer(Modifier.height(10.dp))
    Tabs(tab) { tab = it }
    LazyColumn(Modifier.weight(1f).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        items(res, key = { it.id }) { i ->
            val has = e.store.data.items.any { it.id == i.id }
            Row2(i) { Btn(if (has) "Ajouté" else "Ajouter", Modifier.width(92.dp), if (has) C.Paper else C.Blue, if (has) C.Ink else C.White, 12.dp, 44.dp, 15) {
                if (has) e.store.remove(i.id) else { e.store.add(i); e.loadEpisodes() }
            } }
        }
        item {
            if (msg.isNotEmpty()) T(msg, color = C.Grey, modifier = Modifier.padding(4.dp, 12.dp))
            if (res.isEmpty()) Card(Modifier.padding(top = 8.dp), 16.dp, 3.dp) { T("Depuis l’appli Spotify", bold = true); T("Touchez Partager sur une série, un album ou un livre, puis choisissez Mon Poste.", 16, C.Grey) }
        }
    }
}

// --- Horaires, compteur, dérogation ---

@Composable
private fun Stepper(title: String, value: String, sub: String, minus: () -> Unit, plus: () -> Unit) = Card {
    T(title, bold = true)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(C.Paper).clickable(onClick = minus).semantics { contentDescription = "Moins, $title" }, Alignment.Center) { Ic(I.Minus, 26.dp) }
        T(value, 40, display = true)
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(C.Paper).clickable(onClick = plus).semantics { contentDescription = "Plus, $title" }, Alignment.Center) { Ic(I.Plus, 26.dp) }
    }
    if (sub.isNotEmpty()) T(sub, 15, C.Grey)
}

@Composable
private fun Times(nav: Nav) {
    val e = nav.e; val s = e.store.data.schedule
    var we by remember { mutableStateOf(false) }
    val h = if (we) s.weekend else s.week
    fun set(n: Hours) { if (n.open >= 0 && n.close <= 1425 && n.open + 15 <= n.close) e.setSchedule(if (we) s.copy(weekend = n) else s.copy(week = n)) }
    Top(nav, "Horaires d’écoute")
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        Row(Modifier, Arrangement.spacedBy(6.dp)) {
            Btn("Lundi à vendredi", Modifier.weight(1f), if (!we) C.Ink else C.White, if (!we) C.White else C.Ink, 14.dp, 48.dp, 16) { we = false }
            Btn("Week-end", Modifier.weight(1f), if (we) C.Ink else C.White, if (we) C.White else C.Ink, 14.dp, 48.dp, 16) { we = true }
        }
        Stepper("La lecture s’ouvre à", clock(h.open), "L’enfant peut relancer la lecture à partir de cette heure.", { set(h.copy(open = h.open - 15)) }, { set(h.copy(open = h.open + 15)) })
        Stepper("La lecture se coupe à", clock(h.close), "Sur le téléphone, en Bluetooth et sur Spotify Connect.", { set(h.copy(close = h.close - 15)) }, { set(h.copy(close = h.close + 15)) })
    }
}

@Composable
private fun MeterPage(nav: Nav) {
    val e = nav.e; val m = e.store.data.meter
    fun set(f: (BookMeter) -> BookMeter) = e.store.update { it.copy(meter = f(it.meter)) }
    val left = (m.leftMs / 60_000).toInt()
    Top(nav, "Compteur de livres")
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        T("L’app compte les heures écoutées ici. Recopiez le temps affiché par Spotify pour rester juste.", 16)
        Stepper("Temps restant ce mois-ci", hm(m.leftMs), "Dans Spotify : Compte, votre abonnement, temps d’écoute.", { set { it.withLeft((left - 1) / 10 * 10) } }, { set { it.withLeft(left / 10 * 10 + 10) } })
        Stepper("Heures par mois", hm(m.includedMin * 60_000L), "Celles de l’extension Livres audio+ de ce compte.",
            { if (m.includedMin > 60) set { it.copy(includedMin = it.includedMin - 60).withLeft(minOf(left, it.includedMin - 60)) } }, { set { it.copy(includedMin = it.includedMin + 60).withLeft(left + 60) } })
        Stepper("Remise à zéro le", "${m.resetDay} du mois", if (m.nextReset.isNotEmpty()) "Prochaine : ${frDate(m.nextReset)}" else "",
            { set { it.withReset(if (it.resetDay == 1) 31 else it.resetDay - 1, e.today()) } }, { set { it.withReset(it.resetDay % 31 + 1, e.today()) } })
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ColumnScope.Grant(nav: Nav) {
    val e = nav.e
    var pick by remember { mutableIntStateOf(30) }
    val now = e.now()
    Top(nav, "Autoriser l’écoute")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        T("Il est ${clock(now.hour * 60 + now.minute)}. La lecture se coupera de nouveau toute seule à la fin.")
        listOf(15 to "15 minutes", 30 to "30 minutes", 60 to "1 heure").forEach { (m, label) ->
            val on = m == pick; val end = now.plusMinutes(m.toLong())
            Row(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(18.dp)).background(if (on) C.Ink else C.White).clickable(role = Role.RadioButton) { pick = m }.padding(horizontal = 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                T(label, 22, if (on) C.White else C.Ink, display = true); T("jusqu’à ${clock(end.hour * 60 + end.minute)}", 16, if (on) C.White else C.Ink)
            }
        }
    }
    Btn("Autoriser", Modifier.fillMaxWidth()) { e.grant(pick); nav.home() }
    Spacer(Modifier.height(16.dp))
}

// --- Compte et code ---

@Composable
private fun Account(nav: Nav, a: Activity) {
    val e = nav.e; val d = e.store.data
    var id by remember { mutableStateOf(d.clientId) }
    Top(nav, "Compte Spotify")
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        if (d.tokens != null) {
            Card { T("Connecté", 15, C.Grey); T(d.account, 20, bold = true); T("Vérifiez que l’appli Spotify du téléphone utilise le même compte.", 16, C.Grey)
                if (e.lastWake.isNotEmpty()) T("Dernier réveil de Spotify : ${e.lastWake}", 16, C.Grey) }
            Btn("Déconnecter", Modifier.fillMaxWidth(), C.White, C.Ink) { e.spotify.logout() }
        } else {
            T("Identifiant de l’app (Client ID)", bold = true)
            Field(id, "32 caractères", { id = it.trim() })
            T("Dans l’espace développeur Spotify, ajoutez l’adresse de retour ${Spotify.REDIRECT} et le compte de votre enfant.", 16, C.Grey)
            val ok = Regex("[0-9a-fA-F]{32}").matches(id)
            Btn("Se connecter à Spotify", Modifier.fillMaxWidth(), if (ok) C.Blue else C.Line, if (ok) C.White else C.Grey) { if (ok) { e.store.update { it.copy(clientId = id) }; nav.login(a) } }
            T("Connectez-vous avec le compte de votre enfant.", 16, C.Grey)
        }
        if (nav.loginMessage.isNotEmpty()) T(nav.loginMessage, color = C.Coral)
    }
}

@Composable
private fun CodePage(nav: Nav, a: Activity) {
    val st = nav.e.store
    var changing by remember { mutableStateOf(false) }
    Top(nav, "Code et empreinte")
    if (changing) Column(Modifier.clip(RoundedCornerShape(18.dp)).background(C.White).padding(18.dp)) { NewPin("Nouveau code", "Quatre chiffres.") { st.setPin(it); changing = false } }
    else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { T("Empreinte ou visage", bold = true); T(if (canBio(a)) "Toute empreinte enregistrée sur ce téléphone ouvre le coin des parents." else "Aucune empreinte enregistrée sur ce téléphone.", 15, C.Grey) }
                if (canBio(a)) Toggle(st.data.biometric, "Empreinte ou visage") { st.update { it.copy(biometric = !it.biometric) } }
            }
        }
        Btn("Changer le code", Modifier.fillMaxWidth()) { changing = true }
    }
}
