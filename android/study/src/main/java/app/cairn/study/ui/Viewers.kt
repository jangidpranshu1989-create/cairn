package app.cairn.study.ui

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.cairn.study.data.Attachment
import app.cairn.study.data.Repo
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Thread-safe PdfRenderer wrapper; pages are rendered lazily at screen width. */
class PdfDoc(f: File) {
    private val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    private val r = PdfRenderer(pfd)
    private val lock = Mutex()
    val count = r.pageCount
    suspend fun ratio(i: Int): Float = lock.withLock { withContext(Dispatchers.IO) { r.openPage(i).use { it.width.toFloat() / it.height } } }
    suspend fun render(i: Int, width: Int): Bitmap = lock.withLock {
        withContext(Dispatchers.IO) {
            r.openPage(i).use { p ->
                val w = width.coerceIn(400, 2000); val h = (w * p.height.toFloat() / p.width).toInt()
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(AColor.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            }
        }
    }
    fun close() { runCatching { r.close(); pfd.close() } }
}

@Composable
fun ZoomBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            off = if (scale == 1f) Offset.Zero else off + pan
        }
    }) { Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = off.x; translationY = off.y }) { content() } }
}

@Composable
fun PdfPages(file: File, modifier: Modifier = Modifier) {
    val doc = remember(file) { runCatching { PdfDoc(file) }.getOrNull() }
    DisposableEffect(doc) { onDispose { doc?.close() } }
    if (doc == null) { Text("Could not open this PDF", color = P.muted, modifier = Modifier.padding(20.dp)); return }
    val state = rememberLazyListState()
    val width = LocalContext.current.resources.displayMetrics.widthPixels
    Box(modifier) {
        ZoomBox(Modifier.fillMaxSize()) {
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize().background(Color(0xFF15171C))) {
                items(doc.count) { i ->
                    val ratio by produceState(0.72f, i) { value = doc.ratio(i) }
                    val bmp by produceState<Bitmap?>(null, i) { value = doc.render(i, width) }
                    Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color.White), contentAlignment = Alignment.Center) {
                        bmp?.let { Image(it.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillWidth) }
                    }
                }
            }
        }
        Text("${state.firstVisibleItemIndex + 1} / ${doc.count}", style = MaterialTheme.typography.labelSmall, color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).background(Color(0x99000000), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

@Composable
fun AttachmentView(a: Attachment, modifier: Modifier = Modifier) {
    val f = remember(a) { Repo.file(a) }
    when (a.kind) {
        "pdf" -> PdfPages(f, modifier)
        else -> ZoomBox(modifier.background(Color(0xFF15171C))) { AsyncImage(f, a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

@Composable
private fun ViewerScreen(id: Long, nav: Nav) {
    val att by produceState<Attachment?>(null, id) { value = Repo.db.attachments().get(id) }
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var del by remember { mutableStateOf(false) }
    val a = att
    Column(Modifier.fillMaxSize()) {
        TopBar(a?.name ?: "", onBack = { nav.back() }, subtitle = a?.subject?.ifBlank { null }) {
            if (a != null) {
                IconBtn(Icons.Rounded.Splitscreen, "Study in focus mode", { nav.go("focus", arg = "att:${a.id}") })
                IconBtn(Icons.Rounded.Share, "Share", {
                    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", Repo.file(a))
                    ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType(if (a.kind == "pdf") "application/pdf" else "image/*").putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                })
                IconBtn(Icons.Rounded.Delete, "Delete", { del = true })
            }
        }
        if (a != null) AttachmentView(a, Modifier.fillMaxSize().padding(bottom = 0.dp))
    }
    if (del && a != null) Confirm("Delete ${a.name}?", "The file will be removed from this device.", onDismiss = { del = false }) { scope.launch { Repo.deleteAttachment(a); nav.back() } }
}

@Composable fun PdfScreen(id: Long, nav: Nav) = ViewerScreen(id, nav)
@Composable fun ImageScreen(id: Long, nav: Nav) = ViewerScreen(id, nav)

