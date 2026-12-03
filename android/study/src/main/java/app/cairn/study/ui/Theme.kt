package app.cairn.study.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.cairn.study.R

/** Cairn "Carbon" look shared with the browser and Cairn Chat: graphite surfaces, cobalt for life, amber for streaks. */
@Immutable
data class Palette(
    val dark: Boolean, val bg: Color, val surface: Color, val surface2: Color, val surface3: Color,
    val line: Color, val text: Color, val muted: Color, val faint: Color,
    val accent: Color, val accentSoft: Color, val flame: Color, val flameSoft: Color,
    val ok: Color, val err: Color, val errSoft: Color, val warn: Color, val frost: Color, val edge: Color,
    val aur1: Color, val aur2: Color, val violet: Color,
)

val Dark = Palette(
    dark = true, bg = Color(0xFF0C0D10), surface = Color(0xFF141518), surface2 = Color(0xFF1B1D21), surface3 = Color(0xFF26292E),
    line = Color(0x18FFFFFF), text = Color(0xFFEDEFF2), muted = Color(0xFF9BA1AB), faint = Color(0xFF646A74),
    accent = Color(0xFF4C8DFF), accentSoft = Color(0x264C8DFF), flame = Color(0xFFFF9F43), flameSoft = Color(0x26FF9F43),
    ok = Color(0xFF4ADE80), err = Color(0xFFF87171), errSoft = Color(0x24F87171), warn = Color(0xFFFBBF24),
    frost = Color(0xB3141518), edge = Color(0x1FFFFFFF), aur1 = Color(0x334C8DFF), aur2 = Color(0x268B5CF6), violet = Color(0xFFA78BFA),
)

val Light = Palette(
    dark = false, bg = Color(0xFFF6F7F9), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF0F1F4), surface3 = Color(0xFFE3E5EA),
    line = Color(0x16101318), text = Color(0xFF111317), muted = Color(0xFF555B66), faint = Color(0xFF9298A2),
    accent = Color(0xFF1D5FE0), accentSoft = Color(0x1A1D5FE0), flame = Color(0xFFE67E22), flameSoft = Color(0x22E67E22),
    ok = Color(0xFF15803D), err = Color(0xFFDC2626), errSoft = Color(0x1ADC2626), warn = Color(0xFFB45309),
    frost = Color(0xCCFFFFFF), edge = Color(0x18101318), aur1 = Color(0x223B82F6), aur2 = Color(0x1AA78BFA), violet = Color(0xFF7C3AED),
)

val LocalPalette = staticCompositionLocalOf { Dark }
val P: Palette @Composable get() = LocalPalette.current

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
)
val Display = FontFamily(Font(R.font.inter_display_bold, FontWeight.Bold))

@Composable
fun StudyTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> true; 2 -> false; else -> isSystemInDarkTheme() }
    val p = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, surfaceVariant = p.surface2, outline = p.line, error = p.err, secondary = p.flame)
        else lightColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, surfaceVariant = p.surface2, outline = p.line, error = p.err, secondary = p.flame)
    val t = Typography().let { b ->
        Typography(
            displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.8).sp),
            headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.4).sp),
            titleLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
            titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
            titleSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
            bodyLarge = TextStyle(fontFamily = Inter, fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontFamily = Inter, fontSize = 14.sp, lineHeight = 20.sp),
            bodySmall = TextStyle(fontFamily = Inter, fontSize = 12.sp, lineHeight = 16.sp),
            labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
            labelMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp),
            labelSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 11.sp),
        )
    }
    CompositionLocalProvider(LocalPalette provides p) { MaterialTheme(colorScheme = scheme, typography = t, content = content) }
}
