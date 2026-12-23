package fr.monposte

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object C {
    val Ink = Color(0xFF17233F); val Paper = Color(0xFFF2F6F8); val Sun = Color(0xFFF6B42C); val Blue = Color(0xFF1F4FBF)
    val Coral = Color(0xFFD9472B); val Sky = Color(0xFFBFE2F2); val Night = Color(0xFF131A38); val Grey = Color(0xFF56617A)
    val Line = Color(0xFFD5DEE5); val White = Color.White
}

private val Body = FontFamily(Font(R.font.atkinson, FontWeight.Normal), Font(R.font.atkinson_bold, FontWeight.Bold))
private val Display = FontFamily(Font(R.font.bricolage, FontWeight.ExtraBold))

@Composable
fun T(
    text: String, size: Int = 17, color: Color = C.Ink, bold: Boolean = false, display: Boolean = false,
    modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE,
) = BasicText(
    text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis,
    style = TextStyle(color = color, fontSize = size.sp, lineHeight = (size * if (display) 1.1 else 1.32).sp, textAlign = align,
        fontFamily = if (display) Display else Body,
        fontWeight = if (display) FontWeight.ExtraBold else if (bold) FontWeight.Bold else FontWeight.Normal),
)

private const val CIRCLE = "a9,9 0 1,0 18,0a9,9 0 1,0 -18,0"
private const val HEART = "M12,20S4,15 4,9.2A4.2,4.2 0 0 1 12,7a4.2,4.2 0 0 1 8,2.2C20,15 12,20 12,20z"

enum class I(val d: String, val fill: Boolean = false) {
    Back("M15,5l-7,7 7,7"), Right("M9,5l7,7-7,7"), Plus("M12,5v14M5,12h14"), Minus("M5,12h14"), Check("M5,12.5l4.5,4.5L19,7.5"),
    Play("M7,4.5v15l12.5,-7.5z", true), Pause("M6,5h4v14h-4zM14,5h4v14h-4z", true),
    Prev("M18,6v12l-9,-6zM5.5,6h1.5v12h-1.5z", true), Next("M6,6v12l9,-6zM17,6h1.5v12h-1.5z", true),
    Heart(HEART, true), HeartOff(HEART),
    Lock("M7,11h10a2,2 0 0 1 2,2v5a2,2 0 0 1 -2,2H7a2,2 0 0 1 -2,-2v-5a2,2 0 0 1 2,-2zM8,11V8a4,4 0 0 1 8,0v3"),
    Phone("M9,3h6a2,2 0 0 1 2,2v14a2,2 0 0 1 -2,2H9a2,2 0 0 1 -2,-2V5a2,2 0 0 1 2,-2zM11,18h2"),
    Head("M4,15v-2a8,8 0 0 1 16,0v2M4.5,14h1a1.5,1.5 0 0 1 1.5,1.5v3a1.5,1.5 0 0 1 -3,0zM19.500,14h-1a1.5,1.5 0 0 0 -1.5,1.5v3a1.5,1.5 0 0 0 3,0z"),
    Speaker("M8.5,3h7a2.5,2.5 0 0 1 2.5,2.5v13a2.5,2.5 0 0 1 -2.5,2.5h-7a2.5,2.5 0 0 1 -2.5,-2.5v-13a2.5,2.5 0 0 1 2.5,-2.5zM9,14.5a3,3 0 1,0 6,0a3,3 0 1,0 -6,0M12,7h.01"),
    Book("M12,6c-2,-1.6 -5,-2 -8,-1.6V19c3,-.4 6,0 8,1.6 2,-1.6 5,-2 8,-1.6V4.4c-3,-.4 -6,0 -8,1.6zM12,6v14"),
    Star("M12,3l2.7,5.8 6.3,.7 -4.7,4.3 1.3,6.2 -5.6,-3.2L6.4,20l1.3,-6.2L3,9.5l6.3,-.7z"),
    Clock("M3,12${CIRCLE}M12,7v5l3.5,2"), Link("M3,12${CIRCLE}M8,12h8M12,8v8"),
    Search("M4.5,11a6.5,6.5 0 1,0 13,0a6.5,6.5 0 1,0 -13,0M16,16l4.5,4.5"),
    Finger("M6,11a6,6 0 0 1 12,0v2M9,19c-.6,-2 -1,-4 -1,-7a4,4 0 0 1 8,0c0,3 .3,5 .8,6.5M12,12c0,3.5 .4,6 1.2,8.5"),
    Erase("M9,6h11v12H9l-6,-6zM12.5,9.5l5,5M17.5,9.5l-5,5"), Trash("M5,7h14M9,7V4h6v3M7,7l1,13h8l1,-13"),
}

@Composable
fun Ic(i: I, size: Dp = 24.dp, color: Color = C.Ink) {
    val path = remember(i) { PathParser().parsePathString(i.d).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (i.fill) drawPath(path, color)
            else drawPath(path, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun RoundBtn(i: I, label: String, size: Dp = 52.dp, bg: Color = C.White, fg: Color = C.Ink, icon: Dp = size / 2, onClick: () -> Unit) =
    Box(Modifier.size(size).clip(CircleShape).background(bg).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label }, Alignment.Center) { Ic(i, icon, fg) }

@Composable
fun Btn(text: String, modifier: Modifier = Modifier, bg: Color = C.Blue, fg: Color = C.White, radius: Dp = 16.dp, height: Dp = 58.dp, size: Int = 18, icon: I? = null, onClick: () -> Unit) =
    Row(modifier.height(height).clip(RoundedCornerShape(radius)).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        Arrangement.Center, Alignment.CenterVertically) {
        if (icon != null) { Ic(icon, 24.dp, fg); Spacer(Modifier.width(10.dp)) }
        T(text, size, fg, bold = true, lines = 1)
    }

@Composable
fun Cover(url: String, size: Dp? = null) = AsyncImage(
    url, null, (if (size != null) Modifier.size(size) else Modifier.fillMaxWidth().aspectRatio(1f)).clip(RoundedCornerShape(4.dp)).background(C.Line),
    contentScale = ContentScale.Crop,
)

@Composable
fun Bar(f: Float, color: Color = C.Blue, h: Dp = 8.dp) =
    Box(Modifier.fillMaxWidth().height(h).clip(CircleShape).background(C.Line)) {
        Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
    }

@Composable
fun Card(modifier: Modifier = Modifier, pad: Dp = 18.dp, gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.White).padding(pad), Arrangement.spacedBy(gap), content = content)

/** Écrans enfant puis adulte. Les écrans adultes n'existent qu'après le code. */
sealed interface S {
    data object Home : S; data object News : S; data object Stories : S; data class Show(val id: String) : S
    data object Books : S; data object Music : S; data object Player : S; data object Output : S
    data class Pin(val then: S) : S
    sealed interface Adult : S
    data object Setup : S
    data object Board : Adult; data object Contents : Adult; data class Add(val link: String? = null) : Adult
    data object Times : Adult; data object Meter : Adult; data object Account : Adult; data object Code : Adult; data object Grant : Adult
}

class Nav(val e: Engine) {
    private val stack = mutableStateListOf<S>(if (e.store.data.pinHash.isEmpty()) S.Setup else S.Home)
    val top get() = stack.last()
    var loginMessage by mutableStateOf("")
    private var loggingIn = false

    fun go(s: S) { stack += s }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun reset(vararg s: S) { stack.clear(); stack.addAll(s) }
    fun home() = reset(S.Home)
    val canBack get() = stack.size > 1

    /** Quitter l'app referme le coin des parents, sauf pendant l'aller-retour vers la page Spotify. */
    fun lock() { if (!loggingIn && stack.any { it is S.Adult || it is S.Pin }) home() }

    fun login(a: Activity) {
        loggingIn = true; loginMessage = ""
        runCatching { a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, e.spotify.loginUri())) }
            .onFailure { loginMessage = "Aucun navigateur sur ce téléphone."; loggingIn = false }
    }

    fun finishLogin(uri: Uri) {
        if (!loggingIn) return
        loggingIn = false
        e.scope.launch {
            loginMessage = try { e.spotify.finishLogin(uri); e.loadEpisodes(true); "" } catch (x: Exception) { x.message ?: "Connexion impossible." }
        }
    }

    fun shared(text: String) {
        if (e.store.data.pinHash.isEmpty()) return
        reset(S.Home, S.Pin(S.Add(text)))
    }
}

@Composable
fun Root(nav: Nav, activity: Activity) {
    val e = nav.e
    var allowed by remember { mutableStateOf(e.allowed()) }
    LaunchedEffect(e.store.data.schedule, e.store.data.overrideUntil) { while (true) { allowed = e.allowed(); delay(1000) } }
    BackHandler(nav.canBack) { nav.back() }
    val s = nav.top
    Box(Modifier.fillMaxSize().background(C.Paper)) {
        when (s) {
            S.Setup -> SetupScreen(nav, activity)
            is S.Pin -> PinScreen(nav, s.then, activity)
            is S.Adult -> AdultScreen(nav, s, activity)
            else -> if (allowed) KidScreen(nav, s, activity) else NightScreen(nav)
        }
    }
}
