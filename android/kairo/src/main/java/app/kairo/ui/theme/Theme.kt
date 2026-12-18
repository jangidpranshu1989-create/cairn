package app.kairo.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kairo.R

@Immutable
data class KairoColors(
    val bg: Color, val bgGlow: Color, val surface: Color, val surfaceAlt: Color, val elevated: Color,
    val ink: Color, val inkSoft: Color, val inkFaint: Color, val line: Color,
    val primary: Color, val primaryPressed: Color, val onPrimary: Color, val accentAI: Color,
    val success: Color, val warning: Color, val danger: Color, val info: Color,
    val userBubble: Color, val scrim: Color, val mascot: Color,
    val primaryInk: Color, val successInk: Color, val warningInk: Color, val dangerInk: Color, val infoInk: Color,
    val dark: Boolean,
) {
    companion object {
        fun of(p: PaletteSpec, dark: Boolean) = KairoColors(
            Color(p.bg), Color(p.bgGlow), Color(p.surface), Color(p.surfaceAlt), Color(p.elevated),
            Color(p.ink), Color(p.inkSoft), Color(p.inkFaint), Color(p.line),
            Color(p.primary), Color(p.primaryPressed), Color(p.onPrimary), Color(p.accentAI),
            Color(p.success), Color(p.warning), Color(p.danger), Color(p.info),
            Color(p.userBubble), Color(p.scrim), Color(p.mascot),
            Color(p.primaryInk), Color(p.successInk), Color(p.warningInk), Color(p.dangerInk), Color(p.infoInk),
            dark,
        )
        val Light = of(Palette.Light, false)
        val Dark = of(Palette.Dark, true)
    }
}

// ------------------------------------------------------------------ type (Section 2.2)
@OptIn(ExperimentalTextApi::class)
private fun fraunces(w: Int) = Font(R.font.fraunces, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("SOFT", 50f), FontVariation.Setting("opsz", 36f)))
@OptIn(ExperimentalTextApi::class)
private fun jakarta(w: Int) = Font(R.font.jakarta, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
@OptIn(ExperimentalTextApi::class)
private fun devanagari(w: Int) = Font(R.font.noto_devanagari, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
@OptIn(ExperimentalTextApi::class)
private fun mono(w: Int) = Font(R.font.jetbrains_mono, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/**
 * Compose picks the first font in a family that matches the weight, and Android falls back per glyph to the next
 * font that has it, so Devanagari is listed in each family: Hindi never drops to a system font.
 */
object Fonts {
    val Fraunces = FontFamily(fraunces(600), fraunces(700), devanagari(600), devanagari(700))
    val Jakarta = FontFamily(jakarta(400), jakarta(500), jakarta(600), jakarta(700), devanagari(400), devanagari(500), devanagari(600), devanagari(700))
    val Devanagari = FontFamily(devanagari(400), devanagari(500), devanagari(600), devanagari(700))
    val Mono = FontFamily(mono(400), mono(600))
}

@Immutable
data class KairoType(
    val display: TextStyle, val title1: TextStyle, val title2: TextStyle, val body: TextStyle, val chatBody: TextStyle,
    val bodyStrong: TextStyle, val caption: TextStyle, val micro: TextStyle, val mono: TextStyle,
) {
    companion object {
        val Default = KairoType(
            display = TextStyle(fontFamily = Fonts.Fraunces, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold),
            title1 = TextStyle(fontFamily = Fonts.Fraunces, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
            title2 = TextStyle(fontFamily = Fonts.Jakarta, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
            body = TextStyle(fontFamily = Fonts.Jakarta, fontSize = 16.sp, lineHeight = 25.sp, fontWeight = FontWeight.Normal),
            chatBody = TextStyle(fontFamily = Fonts.Jakarta, fontSize = 16.sp, lineHeight = 26.sp, fontWeight = FontWeight.Normal),
            bodyStrong = TextStyle(fontFamily = Fonts.Jakarta, fontSize = 16.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
            caption = TextStyle(fontFamily = Fonts.Jakarta, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
            micro = TextStyle(fontFamily = Fonts.Jakarta, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
            mono = TextStyle(fontFamily = Fonts.Mono, fontSize = 13.sp, lineHeight = 18.sp),
        )
    }
}

/** True when the text is mostly Devanagari: those lines get 2sp more line height (Section 2.2). */
fun isDevanagari(s: CharSequence): Boolean {
    var dev = 0; var latin = 0
    for (c in s) { if (c in '\u0900'..'\u097F') dev++ else if (c.isLetter()) latin++ }
    return dev > 0 && dev >= latin
}
fun TextStyle.forText(s: CharSequence): TextStyle = if (isDevanagari(s)) copy(lineHeight = (lineHeight.value + 2).sp) else this

// ------------------------------------------------------------------ shape, spacing, motion (2.3, 2.4)
object Space { val x1 = 4.dp; val x2 = 8.dp; val x3 = 12.dp; val x4 = 16.dp; val x5 = 20.dp; val x6 = 24.dp; val x8 = 32.dp; val x10 = 40.dp; val x14 = 56.dp; val screen = 20.dp }
object Radii {
    val chip = RoundedCornerShape(999.dp); val button = RoundedCornerShape(16.dp); val input = RoundedCornerShape(24.dp)
    val card = RoundedCornerShape(20.dp); val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    /** Bubble with the 6dp tail corner at the bottom right (user messages are right-aligned). */
    val bubbleUser = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
}
object Motion {
    val Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    const val PRESS = 120; const val SMALL = 200; const val SHEET = 320; const val HERO = 480
    fun <T> tw(ms: Int) = tween<T>(ms, easing = Easing)
    fun <T> springy() = spring<T>(stiffness = 380f, dampingRatio = 28f / (2f * kotlin.math.sqrt(380f)))
    const val PRESS_SCALE = 0.97f
    @Suppress("unused") val NoBounce = Spring.DampingRatioNoBouncy
}

@Immutable
data class KairoPrefsLocal(val reduceMotion: Boolean = false, val haptics: Boolean = true)

val LocalKairoColors = staticCompositionLocalOf { KairoColors.Light }
val LocalKairoType = staticCompositionLocalOf { KairoType.Default }
val LocalKairoPrefs = staticCompositionLocalOf { KairoPrefsLocal() }

object K {
    val c: KairoColors @Composable @ReadOnlyComposable get() = LocalKairoColors.current
    val t: KairoType @Composable @ReadOnlyComposable get() = LocalKairoType.current
    val prefs: KairoPrefsLocal @Composable @ReadOnlyComposable get() = LocalKairoPrefs.current
}

enum class ThemeMode { System, Light, Dark }

@Composable
fun KairoTheme(mode: ThemeMode = ThemeMode.System, prefs: KairoPrefsLocal = KairoPrefsLocal(), content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.System -> isSystemInDarkTheme(); ThemeMode.Light -> false; ThemeMode.Dark -> true }
    val c = if (dark) KairoColors.Dark else KairoColors.Light
    // Material components (text selection, ripples, dialogs) follow the same tokens.
    val m3 = if (dark) darkColorScheme(primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.ink, surface = c.surface, onSurface = c.ink, surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.inkSoft, outline = c.line, error = c.danger, secondary = c.accentAI)
    else lightColorScheme(primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.ink, surface = c.surface, onSurface = c.ink, surfaceVariant = c.surfaceAlt, onSurfaceVariant = c.inkSoft, outline = c.line, error = c.danger, secondary = c.accentAI)
    // Status and navigation bar icons follow Kairo's theme, not the phone's: dark icons on Chai Cream, light on Raat Chai.
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val w = (view.context as? android.app.Activity)?.window
        if (w != null) runCatching { androidx.core.view.WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    }
    CompositionLocalProvider(LocalKairoColors provides c, LocalKairoType provides KairoType.Default, LocalKairoPrefs provides prefs) {
        MaterialTheme(colorScheme = m3, content = content)
    }
}
