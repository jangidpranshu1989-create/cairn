package app.cairn.chat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.R
import app.cairn.chat.data.Store

/**
 * Cairn "Carbon": graphite surfaces and one cobalt accent. Calm, sharp and focused, like a well-made tool.
 * Blue marks everything alive (send, Cairn working, links); everything else stays neutral.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    val chrome: Color, val bg: Color, val surface: Color, val surface2: Color, val surface3: Color,
    val line: Color, val line2: Color, val text: Color, val muted: Color, val faint: Color,
    val accent: Color, val accentInk: Color, val agent: Color, val agentSoft: Color,
    val ok: Color, val err: Color, val warn: Color, val scrim: Color, val glass: Color,
    val g1: Color, val g2: Color, val g3: Color, val bubble: Color,
    /** Glass: translucent fill over the blurred backdrop, a hairline edge, and the three soft aurora lights behind everything. */
    val frost: Color = Color(0x8C101114), val edge: Color = Color(0x1AFFFFFF),
    val aur1: Color = Color(0x384C8DFF), val aur2: Color = Color(0x2A8B5CF6), val aur3: Color = Color(0x1F22D3EE),
)

val DarkPalette = Palette(
    dark = true,
    chrome = Color(0xFF0A0B0D), bg = Color(0xFF0C0D10), surface = Color(0xFF141518), surface2 = Color(0xFF1B1D21), surface3 = Color(0xFF26292E),
    line = Color(0x14FFFFFF), line2 = Color(0x22FFFFFF), text = Color(0xFFEDEFF2), muted = Color(0xFF9BA1AB), faint = Color(0xFF646A74),
    accent = Color(0xFFEDEFF2), accentInk = Color(0xFF0C0D10), agent = Color(0xFF4C8DFF), agentSoft = Color(0x224C8DFF),
    ok = Color(0xFF4ADE80), err = Color(0xFFF87171), warn = Color(0xFFFBBF24), scrim = Color(0xB3050607), glass = Color(0xE60F1013),
    g1 = Color(0xFF2F6BFF), g2 = Color(0xFF3D7BFF), g3 = Color(0xFF4C8DFF), bubble = Color(0xFF1E2126),
)

val LightPalette = Palette(
    dark = false,
    chrome = Color(0xFFF4F5F7), bg = Color(0xFFFAFAFB), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF1F2F4), surface3 = Color(0xFFE4E6EA),
    line = Color(0x14101318), line2 = Color(0x24101318), text = Color(0xFF111317), muted = Color(0xFF555B66), faint = Color(0xFF9298A2),
    accent = Color(0xFF111317), accentInk = Color(0xFFFFFFFF), agent = Color(0xFF1D5FE0), agentSoft = Color(0x161D5FE0),
    ok = Color(0xFF15803D), err = Color(0xFFDC2626), warn = Color(0xFFB45309), scrim = Color(0x66000000), glass = Color(0xE6F6F7F9),
    g1 = Color(0xFF1D4ED8), g2 = Color(0xFF1F5AE6), g3 = Color(0xFF2563EB), bubble = Color(0xFFECEEF1),
    frost = Color(0xA6FFFFFF), edge = Color(0x14101318),
    aur1 = Color(0x2E3B82F6), aur2 = Color(0x24A78BFA), aur3 = Color(0x1E22D3EE),
)

/** Observable current palette; reading any colour from [C] subscribes the composable to theme changes. */
object C {
    var p by mutableStateOf(DarkPalette)
    val dark get() = p.dark
    val chrome get() = p.chrome; val bg get() = p.bg; val surface get() = p.surface; val surface2 get() = p.surface2; val surface3 get() = p.surface3
    val line get() = p.line; val line2 get() = p.line2; val text get() = p.text; val muted get() = p.muted; val faint get() = p.faint
    val accent get() = p.accent; val accentInk get() = p.accentInk; val agent get() = p.agent; val agentSoft get() = p.agentSoft
    val ok get() = p.ok; val err get() = p.err; val warn get() = p.warn; val scrim get() = p.scrim; val glass get() = p.glass
    val g1 get() = p.g1; val g2 get() = p.g2; val g3 get() = p.g3; val bubble get() = p.bubble
    val frost get() = p.frost; val edge get() = p.edge
    /** The accent fill (a near-solid cobalt gradient). Names kept from the old palette so call sites stay the same. */
    val aurora get() = androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.g1, p.g2, p.g3))
    val auroraH get() = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(p.g1, p.g2, p.g3))
}

/** Inter (SIL Open Font License, rsms.me/inter) — bundled, so the app never downloads fonts. Display cut for large titles. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_bold, FontWeight.ExtraBold),
)
val InterDisplay = FontFamily(
    Font(R.font.inter_display_semibold, FontWeight.SemiBold),
    Font(R.font.inter_display_semibold, FontWeight.Medium),
    Font(R.font.inter_display_bold, FontWeight.Bold),
)

private val trim = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private fun t(size: Float, line: Float, w: FontWeight = FontWeight.Normal, track: Float = 0f, fam: FontFamily = Inter) =
    TextStyle(fontFamily = fam, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = track.sp, lineHeightStyle = trim)

/** Type scale: tight negative tracking on display sizes, neutral on body, slightly open on micro labels. */
val CairnType = Typography(
    displayLarge = t(44f, 48f, FontWeight.Bold, -1.6f, InterDisplay),
    displayMedium = t(36f, 40f, FontWeight.Bold, -1.2f, InterDisplay),
    displaySmall = t(30f, 36f, FontWeight.Bold, -0.9f, InterDisplay),
    headlineMedium = t(26f, 32f, FontWeight.Bold, -0.6f, InterDisplay),
    headlineSmall = t(22f, 28f, FontWeight.Bold, -0.45f, InterDisplay),
    titleLarge = t(19f, 26f, FontWeight.Bold, -0.3f),
    titleMedium = t(16.5f, 23f, FontWeight.Bold, -0.15f),
    titleSmall = t(14.5f, 20f, FontWeight.SemiBold, -0.05f),
    bodyLarge = t(16f, 25f, FontWeight.Medium, -0.15f),
    bodyMedium = t(14.5f, 21f, FontWeight.Medium, -0.08f),
    bodySmall = t(12.5f, 17f, FontWeight.Medium),
    labelLarge = t(15f, 20f, FontWeight.SemiBold, -0.1f),
    labelMedium = t(13f, 18f, FontWeight.Medium),
    labelSmall = t(11f, 14f, FontWeight.SemiBold, 0.5f),
)

@Composable
fun ChatTheme(content: @Composable () -> Unit) {
    val sys = isSystemInDarkTheme()
    val dark = when (Store.theme) { "light" -> false; "dark" -> true; else -> sys }
    val pal = if (dark) DarkPalette else LightPalette
    // Swap the palette synchronously so the very first frame after a theme change is already correct.
    if (C.p != pal) C.p = pal
    val scheme = if (dark) darkColorScheme(
        primary = pal.accent, onPrimary = pal.accentInk, secondary = pal.agent, background = pal.bg, onBackground = pal.text,
        surface = pal.surface, onSurface = pal.text, surfaceVariant = pal.surface2, onSurfaceVariant = pal.muted, error = pal.err,
        outline = pal.line2, outlineVariant = pal.line, surfaceContainer = pal.surface, surfaceContainerHigh = pal.surface2,
        surfaceContainerHighest = pal.surface3, surfaceContainerLow = pal.surface, inverseSurface = pal.text, inverseOnSurface = pal.bg,
    ) else lightColorScheme(
        primary = pal.accent, onPrimary = pal.accentInk, secondary = pal.agent, background = pal.bg, onBackground = pal.text,
        surface = pal.surface, onSurface = pal.text, surfaceVariant = pal.surface2, onSurfaceVariant = pal.muted, error = pal.err,
        outline = pal.line2, outlineVariant = pal.line, surfaceContainer = pal.surface, surfaceContainerHigh = pal.surface2,
        surfaceContainerHighest = pal.surface3, surfaceContainerLow = pal.surface, inverseSurface = pal.text, inverseOnSurface = pal.bg,
    )
    MaterialTheme(colorScheme = scheme, typography = CairnType, content = content)
}

// ---------------------------------------------------------------- Mark
private val STONES = listOf(
    "M4.3 17.4c0-2 3.4-3.3 7.9-3.3 4.4 0 7.5 1.3 7.5 3.3 0 1.8-3 2.9-7.6 2.9-4.7 0-7.8-1.1-7.8-2.9Z",
    "M6.6 11c0-1.7 2.3-2.9 5.3-2.9 3 0 4.9 1.1 4.9 2.7 0 1.6-2.1 2.6-5.1 2.6-3 0-5.1-1-5.1-2.4Z",
    "M9.3 5.75c0-1.3 1.3-2.3 3.1-2.3 1.7 0 2.7.9 2.7 2.1 0 1.2-1.2 2-2.9 2-1.8 0-2.9-.7-2.9-1.8Z",
)
private val stonePaths by lazy { STONES.map { PathParser().parsePathString(it).toPath() } }

/**
 * The Cairn mark: three balanced stones. The top stone carries the cobalt accent — it's the "agent" stone.
 * [lift] (0..1) raises the top stone slightly; the agent uses it as a breathing animation while it works.
 */
@Composable
fun Logo(size: Dp = 40.dp, modifier: Modifier = Modifier, color: Color = C.text, top: Color = C.agent, lift: Float = 0f) {
    val paths = remember { stonePaths }
    Canvas(modifier.size(size)) {
        val s = this.size.width / 24f
        scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(paths[0], color); drawPath(paths[1], color)
            translate(0f, -1.1f * lift) { drawPath(paths[2], top) }
        }
    }
}

// ---------------------------------------------------------------- Icons
/** Builds a Lucide icon (24×24, 1.75 stroke, round caps) as a Compose vector. Called lazily from [Ic]. */
fun lucide(name: String, filled: Boolean, vararg d: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        d.forEach {
            addPath(PathParser().parsePathString(it).toNodes(), fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black), strokeLineWidth = 1.75f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
    }.build()


// ---------------------------------------------------------------- Glass
/** The shared blur source: everything drawn under [hazeSource] can be frosted by the bars and sheets on top. */
val LocalHaze = androidx.compose.runtime.staticCompositionLocalOf<dev.chrisbanes.haze.HazeState?> { null }

/** Frosted glass: blurs what's behind (Android 12+), tints it, adds a hairline edge. */
@Composable
fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape, edge: Boolean = true, strong: Boolean = false): Modifier {
    val st = LocalHaze.current
    val tint = if (strong) C.frost.copy(alpha = minOf(1f, C.frost.alpha + .14f)) else C.frost
    val base = this.then(Modifier.clip(shape))
    val frosted = if (st != null) base.hazeChild(st, HazeStyle(backgroundColor = C.bg, tint = HazeTint(tint), blurRadius = 26.dp, noiseFactor = .05f))
        else base.background(tint)
    return if (edge) frosted.border(1.dp, C.edge, shape) else frosted
}

/** Soft, slowly drifting lights behind the chat (very low contrast so text stays crisp). */
@Composable
fun Aurora(modifier: Modifier = Modifier, paused: Boolean = false) {
    // Driven by Animatables rather than an infinite transition so the drift can freeze while an
    // answer streams: redrawing a blurred full-screen gradient every frame competes with text layout.
    val ta = remember { androidx.compose.animation.core.Animatable(0f) }
    val tb = remember { androidx.compose.animation.core.Animatable(0f) }
    val still = androidx.compose.ui.platform.LocalInspectionMode.current
    LaunchedEffect(paused) {
        if (paused || still) return@LaunchedEffect
        launch { while (true) ta.animateTo(if (ta.value < .5f) 1f else 0f, androidx.compose.animation.core.tween(18000, easing = androidx.compose.animation.core.LinearEasing)) }
        launch { while (true) tb.animateTo(if (tb.value < .5f) 1f else 0f, androidx.compose.animation.core.tween(23000, easing = androidx.compose.animation.core.LinearEasing)) }
    }
    val p = C.p
    Canvas(modifier) {
        val w = size.width; val h = size.height; val r = maxOf(w, h)
        fun blob(c: Color, x: Float, y: Float, rad: Float) = drawCircle(
            androidx.compose.ui.graphics.Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), center = androidx.compose.ui.geometry.Offset(x, y), radius = rad),
            radius = rad, center = androidx.compose.ui.geometry.Offset(x, y))
        val a = ta.value; val b = tb.value
        blob(p.aur1, w * (0.1f + 0.3f * a), h * (0.08f + 0.1f * b), r * 0.55f)
        blob(p.aur2, w * (0.95f - 0.25f * b), h * (0.35f + 0.2f * a), r * 0.5f)
        blob(p.aur3, w * (0.3f + 0.4f * b), h * (0.95f - 0.15f * a), r * 0.5f)
    }
}
