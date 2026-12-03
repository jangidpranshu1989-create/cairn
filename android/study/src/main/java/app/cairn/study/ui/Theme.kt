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

/** "Lilac" look: soft lavender canvas, white cards, pastel lilac/lemon/pink tiles and ink-black pills. */
@Immutable
data class Palette(
    val dark: Boolean, val bg: Color, val surface: Color, val surface2: Color, val surface3: Color,
    val line: Color, val text: Color, val muted: Color, val faint: Color,
    val accent: Color, val accentSoft: Color, val flame: Color, val flameSoft: Color,
    val ok: Color, val err: Color, val errSoft: Color, val warn: Color, val frost: Color, val edge: Color,
    val aur1: Color, val aur2: Color, val violet: Color,
    val lilac: Color, val lemon: Color, val pink: Color, val ink: Color, val onInk: Color, val onPastel: Color,
)

val Light = Palette(
    dark = false, bg = Color(0xFFEFEDF4), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF5F3F9), surface3 = Color(0xFFE6E2EE),
    line = Color(0x12141217), text = Color(0xFF141217), muted = Color(0xFF6E6878), faint = Color(0xFFA49EAE),
    accent = Color(0xFF7A5AE0), accentSoft = Color(0xFFE6DCFB), flame = Color(0xFFEE8E2E), flameSoft = Color(0xFFFCEBD6),
    ok = Color(0xFF239B62), err = Color(0xFFDE4F5A), errSoft = Color(0xFFFBE3E5), warn = Color(0xFFC98A0C),
    frost = Color(0xE6FFFFFF), edge = Color(0x14141217), aur1 = Color(0x00000000), aur2 = Color(0x00000000), violet = Color(0xFF9B6BF0),
    lilac = Color(0xFFCBB7F6), lemon = Color(0xFFF8E79C), pink = Color(0xFFEBAAF3), ink = Color(0xFF16141A), onInk = Color(0xFFFFFFFF), onPastel = Color(0xFF16141A),
)

val Dark = Palette(
    dark = true, bg = Color(0xFF111015), surface = Color(0xFF1C1A21), surface2 = Color(0xFF24222A), surface3 = Color(0xFF302D37),
    line = Color(0x14FFFFFF), text = Color(0xFFF2F0F6), muted = Color(0xFFA19BAB), faint = Color(0xFF6C6676),
    accent = Color(0xFFB9A0F7), accentSoft = Color(0xFF2E2840), flame = Color(0xFFFFA94D), flameSoft = Color(0xFF3A2C1C),
    ok = Color(0xFF4ADE80), err = Color(0xFFF87171), errSoft = Color(0xFF3A2024), warn = Color(0xFFFBBF24),
    frost = Color(0xE61C1A21), edge = Color(0x1AFFFFFF), aur1 = Color(0x00000000), aur2 = Color(0x00000000), violet = Color(0xFFC4A5FF),
    lilac = Color(0xFFB9A2F2), lemon = Color(0xFFEFDB86), pink = Color(0xFFE29BEC), ink = Color(0xFF000000), onInk = Color(0xFFFFFFFF), onPastel = Color(0xFF16141A),
)

val LocalPalette = staticCompositionLocalOf { Light }
val P: Palette @Composable get() = LocalPalette.current

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold), Font(R.font.inter_bold, FontWeight.Bold),
)
val Display = FontFamily(Font(R.font.inter_display_bold, FontWeight.Bold))

@Composable
fun StudyTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) { 1 -> true; 0 -> isSystemInDarkTheme(); else -> false }
    val p = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, surfaceVariant = p.surface2, outline = p.line, error = p.err, secondary = p.flame)
        else lightColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, surfaceVariant = p.surface2, outline = p.line, error = p.err, secondary = p.flame)
    val t = Typography().let { b ->
        Typography(
            displayLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 56.sp, letterSpacing = (-1.5).sp),
            displayMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 42.sp, letterSpacing = (-1.2).sp),
            displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.8).sp),
            headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = (-0.6).sp),
            headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.4).sp),
            titleLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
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
