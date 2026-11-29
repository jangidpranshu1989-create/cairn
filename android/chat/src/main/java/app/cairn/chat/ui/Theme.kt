package app.cairn.chat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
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
 * Cairn "Aurora": deep ink surfaces with one signature gradient — violet → aqua → coral, like dusk over the Aravallis.
 * The gradient marks everything alive (send, the orb, Cairn working); everything else stays calm and neutral.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    val chrome: Color, val bg: Color, val surface: Color, val surface2: Color, val surface3: Color,
    val line: Color, val line2: Color, val text: Color, val muted: Color, val faint: Color,
    val accent: Color, val accentInk: Color, val agent: Color, val agentSoft: Color,
    val ok: Color, val err: Color, val warn: Color, val scrim: Color, val glass: Color,
    val g1: Color, val g2: Color, val g3: Color, val bubble: Color,
)

val DarkPalette = Palette(
    dark = true,
    chrome = Color(0xFF0D0E13), bg = Color(0xFF101117), surface = Color(0xFF171922), surface2 = Color(0xFF1F222D), surface3 = Color(0xFF2A2E3B),
    line = Color(0x14FFFFFF), line2 = Color(0x24FFFFFF), text = Color(0xFFF2F3F7), muted = Color(0xFFA6ABBC), faint = Color(0xFF6C7286),
    accent = Color(0xFFF2F3F7), accentInk = Color(0xFF101117), agent = Color(0xFFA89BFF), agentSoft = Color(0x24A89BFF),
    ok = Color(0xFF6EE7B7), err = Color(0xFFFF8A7A), warn = Color(0xFFFBCB6B), scrim = Color(0xB3070810), glass = Color(0xD9121319),
    g1 = Color(0xFF8B7BFF), g2 = Color(0xFF45D4E8), g3 = Color(0xFFFF9E7D), bubble = Color(0xFF242838),
)

val LightPalette = Palette(
    dark = false,
    chrome = Color(0xFFF3F3F8), bg = Color(0xFFFAFAFC), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF0F0F6), surface3 = Color(0xFFE3E4EE),
    line = Color(0x12101030), line2 = Color(0x22101030), text = Color(0xFF14151C), muted = Color(0xFF575B6C), faint = Color(0xFF9599AA),
    accent = Color(0xFF14151C), accentInk = Color(0xFFFFFFFF), agent = Color(0xFF5B47F5), agentSoft = Color(0x175B47F5),
    ok = Color(0xFF15803D), err = Color(0xFFD9463A), warn = Color(0xFF9A6B00), scrim = Color(0x66000010), glass = Color(0xE6F7F7FB),
    g1 = Color(0xFF6A55FF), g2 = Color(0xFF14B8D4), g3 = Color(0xFFFF7E5F), bubble = Color(0xFFEEEDFB),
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
    /** The signature Aurora gradient (left → right). */
    val aurora get() = androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.g1, p.g2, p.g3))
    val auroraH get() = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(p.g1, p.g2, p.g3))
}

/** Inter (SIL Open Font License, rsms.me/inter) — bundled, so the app never downloads fonts. Display cut for large titles. */
val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_semibold, FontWeight.Bold),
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
    displayLarge = t(44f, 48f, FontWeight.SemiBold, -1.6f, InterDisplay),
    displayMedium = t(36f, 40f, FontWeight.SemiBold, -1.2f, InterDisplay),
    displaySmall = t(30f, 36f, FontWeight.SemiBold, -0.9f, InterDisplay),
    headlineMedium = t(26f, 32f, FontWeight.SemiBold, -0.6f, InterDisplay),
    headlineSmall = t(22f, 28f, FontWeight.SemiBold, -0.45f, InterDisplay),
    titleLarge = t(19f, 25f, FontWeight.SemiBold, -0.3f),
    titleMedium = t(16f, 22f, FontWeight.SemiBold, -0.15f),
    titleSmall = t(14f, 20f, FontWeight.Medium, -0.05f),
    bodyLarge = t(15.5f, 23f, track = -0.1f),
    bodyMedium = t(14f, 20f, track = -0.05f),
    bodySmall = t(12.5f, 17f),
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
 * The Cairn mark: three balanced stones. The top stone carries the sandstone accent — it's the "agent" stone.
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

