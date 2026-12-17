package app.kairo.system

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.kairo.core.MdText
import app.kairo.data.Doc
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Export a Make document as PDF (Android PdfDocument), DOCX (a minimal OOXML zip) or Markdown. No third-party SDKs. */
object Exporter {
    fun dir(ctx: Context) = File(ctx.cacheDir, "exports").apply { mkdirs() }
    private fun safe(t: String) = t.replace(Regex("[^A-Za-z0-9\\u0900-\\u097F _-]"), "").trim().ifBlank { "kairo" }.take(60)

    fun md(ctx: Context, d: Doc): File = File(dir(ctx), safe(d.title) + ".md").apply { writeText(withSources(d)) }

    private fun withSources(d: Doc) = d.md + if (d.sources.isEmpty()) "" else "\n\n---\n" + d.sources.mapIndexed { i, s -> "[${i + 1}] ${s.title} — ${s.url}" }.joinToString("\n")

    /** Plain lines for PDF/DOCX: markdown is stripped so no raw syntax ends up in the file. */
    fun lines(d: Doc): List<Pair<String, Boolean>> = withSources(d).lines().map { l ->
        val h = l.trimStart().startsWith("#")
        MdText.strip(l).replace(Regex("^\\s*[-*]\\s+\\[( |x|X)]\\s*")) { if (it.value.contains('x', true)) "☑ " else "☐ " } to h
    }

    fun pdf(ctx: Context, d: Doc): File {
        val f = File(dir(ctx), safe(d.title) + ".pdf"); val doc = PdfDocument()
        val w = 595; val h = 842; val m = 48
        val body = TextPaint().apply { textSize = 11f; isAntiAlias = true }
        val head = TextPaint(body).apply { textSize = 15f; isFakeBoldText = true }
        var page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create()); var y = m.toFloat(); var n = 1
        val all = listOf(d.title to true) + lines(d)
        for ((text, isHead) in all) {
            val lay = StaticLayout.Builder.obtain(text.ifEmpty { " " }, 0, text.ifEmpty { " " }.length, if (isHead) head else body, w - 2 * m).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            if (y + lay.height > h - m) { doc.finishPage(page); n++; page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create()); y = m.toFloat() }
            page.canvas.save(); page.canvas.translate(m.toFloat(), y); lay.draw(page.canvas); page.canvas.restore(); y += lay.height + 4
        }
        doc.finishPage(page); f.outputStream().use { doc.writeTo(it) }; doc.close(); return f
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun docx(ctx: Context, d: Doc): File {
        val f = File(dir(ctx), safe(d.title) + ".docx")
        val paras = (listOf(d.title to true) + lines(d)).joinToString("") { (t, head) ->
            "<w:p>" + (if (head) "<w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>" else "") + "<w:r>" + (if (head) "<w:rPr><w:b/><w:sz w:val=\"30\"/></w:rPr>" else "") +
                "<w:t xml:space=\"preserve\">${esc(t)}</w:t></w:r></w:p>"
        }
        val parts = mapOf(
            "[Content_Types].xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
            "_rels/.rels" to "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
            "word/document.xml" to "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$paras</w:body></w:document>",
        )
        ZipOutputStream(f.outputStream()).use { z -> parts.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        return f
    }
}
