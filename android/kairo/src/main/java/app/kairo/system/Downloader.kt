package app.kairo.system

import app.kairo.data.mimeOf
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Downloads a public file over https into Kairo's files folder (papers, notes, sheets). No logins, no paywall tricks:
 * plain GET, redirects followed, 30 MB cap, and the bytes must match the type (a "PDF" must start with %PDF).
 */
object Downloader {
    const val MAX_BYTES = 30L * 1024 * 1024
    private val ok = setOf("pdf", "docx", "pptx", "xlsx", "csv", "txt", "md", "png", "jpg", "jpeg", "webp")
    private val byMime = mapOf("application/pdf" to "pdf", "text/csv" to "csv", "text/plain" to "txt", "text/markdown" to "md", "image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx", "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx")
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).followRedirects(true).build()

    fun fetch(url: String, name: String, dir: File): Pair<File, String> {
        require(url.startsWith("https://")) { "only https links" }
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Kairo/1.1").header("Accept", "*/*").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("the site answered ${r.code}")
            val body = r.body ?: throw IOException("empty answer")
            if (body.contentLength() > MAX_BYTES) throw IOException("file is larger than 30 MB")
            val ctype = body.contentType()?.let { "${it.type}/${it.subtype}" }.orEmpty()
            val urlExt = r.request.url.pathSegments.lastOrNull().orEmpty().substringAfterLast('.', "").lowercase()
            val ext = byMime[ctype] ?: urlExt.takeIf { it in ok } ?: throw IOException(if (ctype == "text/html") "that link is a web page, not a file" else "unsupported file type ($ctype)")
            val base = Exporter.safeName(name.ifBlank { r.request.url.pathSegments.lastOrNull().orEmpty().substringBeforeLast('.') }).removeSuffix(".$ext")
            val out = File(dir, "$base.$ext"); val tmp = File(dir, "$base.$ext.part")
            var total = 0L
            body.byteStream().use { inp -> tmp.outputStream().use { o -> val buf = ByteArray(64 * 1024)
                while (true) { val n = inp.read(buf); if (n < 0) break; total += n; if (total > MAX_BYTES) { tmp.delete(); throw IOException("file is larger than 30 MB") }; o.write(buf, 0, n) } } }
            if (total == 0L) { tmp.delete(); throw IOException("empty file") }
            if (ext == "pdf" && tmp.inputStream().use { ByteArray(5).let { b -> val n = it.read(b); String(b, 0, maxOf(n, 0)) } } != "%PDF-") { tmp.delete(); throw IOException("that link didn't return a real PDF (maybe a login or paywall page)") }
            if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
            return out to mimeOf(out.name)
        }
    }
}
