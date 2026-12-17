package app.kairo.ui.theme

/**
 * Warm Night and Chai Cream: the semantic colour tokens (Section 2.1). Screens never use hex values; they read these
 * through [KairoColors]. Stored as ARGB so the contrast tests can run on the JVM without Compose.
 */
data class PaletteSpec(
    val bg: Long, val bgGlow: Long, val surface: Long, val surfaceAlt: Long, val elevated: Long,
    val ink: Long, val inkSoft: Long, val inkFaint: Long, val line: Long,
    val primary: Long, val primaryPressed: Long, val onPrimary: Long, val accentAI: Long,
    val success: Long, val warning: Long, val danger: Long, val info: Long,
    val userBubble: Long, val scrim: Long,
    /**
     * Text/icon variants of the accent colours. In light mode Kesar, Pista, Haldi, Anaar and Neel are below 4.5:1 on
     * cream, so text and icons use these deeper shades of the same hue; fills keep the token colour. In dark mode they
     * equal the tokens (already above 4.5:1).
     */
    val primaryInk: Long = primary, val successInk: Long = success, val warningInk: Long = warning,
    val dangerInk: Long = danger, val infoInk: Long = info,
    /** Mascot body, fixed in both themes. */
    val mascot: Long = 0xFFFFF1DC,
)

object Palette {
    val Light = PaletteSpec(
        bg = 0xFFFBF6EE, bgGlow = 0xFFFFE7CC, surface = 0xFFFFFFFF, surfaceAlt = 0xFFF4ECDF, elevated = 0xFFFFFDF9,
        ink = 0xFF2B2118, inkSoft = 0xFF6B5B4D, inkFaint = 0xFF948371 /* spec #9C8B7A is 2.80:1 on surfaceAlt; nudged to pass 3:1 */, line = 0xFFE8DCCB,
        primary = 0xFFF08A3C, primaryPressed = 0xFFD9742A, onPrimary = 0xFF2B1606, accentAI = 0xFF7B5BA6,
        success = 0xFF4E9A5B, warning = 0xFFE0A526, danger = 0xFFD2493F, info = 0xFF3F78B5,
        userBubble = 0xFFFDE3C8, scrim = 0x732B2118, // rgba(43,33,24,0.45)
        primaryInk = 0xFF9E4E16, successInk = 0xFF357040, warningInk = 0xFF7D5800, dangerInk = 0xFFB53A31, infoInk = 0xFF33669C,
    )
    val Dark = PaletteSpec(
        bg = 0xFF17120F, bgGlow = 0xFF2A1B12, surface = 0xFF211A16, surfaceAlt = 0xFF2B221C, elevated = 0xFF352A23,
        ink = 0xFFF6EDE1, inkSoft = 0xFFBFAF9D, inkFaint = 0xFF8A7B6C, line = 0xFF3A2F27,
        primary = 0xFFFF9A4D, primaryPressed = 0xFFE8843A, onPrimary = 0xFF2B1606, accentAI = 0xFFB79CE0,
        success = 0xFF7FC48B, warning = 0xFFF2C45A, danger = 0xFFF0776E, info = 0xFF7FB0E6,
        userBubble = 0xFF3B2A1E, scrim = 0x99000000, // rgba(0,0,0,0.6)
    )
}

/** WCAG 2.x contrast ratio between two opaque ARGB colours. */
object Contrast {
    private fun channel(c: Int): Double { val s = c / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
    fun luminance(argb: Long): Double {
        val r = ((argb shr 16) and 0xFF).toInt(); val g = ((argb shr 8) and 0xFF).toInt(); val b = (argb and 0xFF).toInt()
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }
    fun ratio(a: Long, b: Long): Double {
        val la = luminance(a); val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }
}
