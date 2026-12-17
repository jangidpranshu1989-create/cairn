package app.kairo.system

import app.kairo.data.Doc
import app.kairo.data.DocKind
import app.kairo.data.Source
import org.junit.Assert.*
import org.junit.Test

class ExporterTest {
    private val d = Doc("1", DocKind.Table, "Bill", "# Bijli\nBill **₹1,240** hai [1].\n\n| Mahina | Bill |\n|---|---|\n| Nov | ₹1,240 |\n- [x] Pay\n- [ ] File", listOf(Source("https://jvvnl.org/b", "JVVNL")), 0)

    @Test fun plainLinesHaveNoRawMarkdownAndKeepSourceNumbers() {
        val ls = Exporter.lines(d).map { it.first }
        assertEquals("Bijli", ls[0]); assertTrue(Exporter.lines(d)[0].second)
        assertEquals("Bill ₹1,240 hai¹.", ls[1])
        assertTrue(ls.contains("Mahina  │  Bill")); assertTrue(ls.contains("Nov  │  ₹1,240"))
        assertTrue(ls.contains("☑ Pay")); assertTrue(ls.contains("☐ File"))
        assertTrue(ls.contains("Source 1: JVVNL — https://jvvnl.org/b"))
        ls.forEach { assertFalse(it, it.contains("**") || it.contains("|") || it.contains("---") || it.contains("[1]")) }
    }
}
