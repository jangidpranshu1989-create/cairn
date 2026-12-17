package app.kairo.ui

import app.kairo.ui.theme.Contrast
import app.kairo.ui.theme.Palette
import app.kairo.ui.theme.PaletteSpec
import org.junit.Assert.assertTrue
import org.junit.Test

/** Section 2.1: body text 4.5:1, large text and icons 3:1, for every pairing the screens actually use, in both themes. */
class ContrastTest {
    private fun check(name: String, p: PaletteSpec, fails: MutableList<String>) {
        val surfaces = mapOf("bg" to p.bg, "surface" to p.surface, "surfaceAlt" to p.surfaceAlt, "elevated" to p.elevated)
        val body = mapOf("ink" to p.ink, "inkSoft" to p.inkSoft, "primaryInk" to p.primaryInk, "accentAI" to p.accentAI,
            "successInk" to p.successInk, "warningInk" to p.warningInk, "dangerInk" to p.dangerInk, "infoInk" to p.infoInk)
        for ((sn, s) in surfaces) for ((tn, t) in body) {
            val r = Contrast.ratio(t, s); if (r < 4.5) fails += "$name $tn on $sn = %.2f (<4.5)".format(r)
        }
        // inkFaint is used only for placeholders/large icons/decorative timestamps: 3:1.
        for ((sn, s) in surfaces) { val r = Contrast.ratio(p.inkFaint, s); if (r < 3.0) fails += "$name inkFaint on $sn = %.2f (<3)".format(r) }
        // Text on fills.
        val fills = listOf("onPrimary/primary" to (p.onPrimary to p.primary), "onPrimary/primaryPressed" to (p.onPrimary to p.primaryPressed),
            "ink/userBubble" to (p.ink to p.userBubble))
        for ((n, pair) in fills) { val r = Contrast.ratio(pair.first, pair.second); if (r < 4.5) fails += "$name $n = %.2f".format(r) }
    }

    @Test fun allPairingsPass() {
        val fails = ArrayList<String>()
        check("light", Palette.Light, fails); check("dark", Palette.Dark, fails)
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    @Test fun ratioIsCorrectForKnownValues() {
        assertTrue(Math.abs(Contrast.ratio(0xFF000000, 0xFFFFFFFF) - 21.0) < 0.01)
        assertTrue(Math.abs(Contrast.ratio(0xFF777777, 0xFFFFFFFF) - 4.48) < 0.01)
    }
}
