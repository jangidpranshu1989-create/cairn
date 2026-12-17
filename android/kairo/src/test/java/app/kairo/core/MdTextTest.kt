package app.kairo.core

import app.kairo.core.MdText.Seg
import org.junit.Assert.*
import org.junit.Test

class MdTextTest {
    @Test fun splitsMathAndLeavesCurrencyAndCode() {
        val s = MdText.split("Area is \$\\pi r^2\$ and costs \$20 or ₹50. `\$x\$` stays.\n\$\$E=mc^2\$\$ end")
        assertEquals(listOf("Prose", "InlineMath", "Prose", "BlockMath", "Prose"), s.map { it::class.simpleName })
        assertEquals("\\pi r^2", s[1].text); assertTrue("\$20" in s[2].text); assertTrue("`\$x\$`" in s[2].text); assertEquals("E=mc^2", s[3].text)
        assertEquals(listOf("Prose", "InlineMath", "Prose", "BlockMath"), MdText.split("a \\(x\\) b \\[y\\]").map { it::class.simpleName })
    }

    @Test fun streamingNeverShowsHalfMath() {
        val s = MdText.split("Formula: \$\$\\frac{a}{b", streaming = true)
        assertTrue(s.last() is Seg.PendingMath); assertFalse(s.any { it is Seg.Prose && "frac" in it.text })
        assertTrue(MdText.split("so \$\\alpha", streaming = true).last() is Seg.PendingMath)
    }

    @Test fun latexToUnicode() {
        assertEquals("πr²", MdText.latexToUnicode("\\pi r^2")!!.replace(" ", ""))
        assertEquals("a/b", MdText.latexToUnicode("\\frac{a}{b}"))
        assertEquals("√(x+1)", MdText.latexToUnicode("\\sqrt{x+1}"))
        assertEquals("x₁ ≤ y", MdText.latexToUnicode("x_1 \\le y"))
        assertNull(MdText.latexToUnicode("\\begin{matrix}1\\end{matrix}"))
        assertNull(MdText.latexToUnicode("\\weirdmacro x"))
    }

    @Test fun stripLeavesNoMarkdownOrLatex() {
        val md = "# Daily Brief\n\n**Bold** and _it_ with [link](https://x.y) and `code`.\n\n- [ ] task one\n1. step\n> [!note] callout\n\n| a | b |\n|---|---|\n\$\$x^2\$\$\nArea \$\\pi r^2\$"
        val p = MdText.strip(md)
        for (bad in listOf("#", "**", "](", "`", "[ ]", "[!note]", "|", "---", "\$", "\\pi")) assertFalse("'$bad' in '$p'", bad in p)
        assertTrue(p.startsWith("Daily Brief Bold and it with link and code. task one step callout"))
        assertTrue(MdText.preview("word ".repeat(100), 30).endsWith("…"))
        assertEquals("Bill ₹1,240 hai.", MdText.strip("Bill **₹1,240** [1] hai."))
    }
}
