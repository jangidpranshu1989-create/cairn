package app.kairo.ui.screens

import android.content.Intent
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kairo.core.MdText
import app.kairo.data.*
import app.kairo.l10n.S
import app.kairo.system.Exporter
import app.kairo.ui.app.AppState
import app.kairo.ui.components.*
import app.kairo.ui.mascot.Mascot
import app.kairo.ui.mascot.MascotState
import app.kairo.ui.md.Markdown
import app.kairo.ui.theme.*
import java.io.File

/** Make (Section 4.6): everything Kairo made, filterable, with plain 2-line previews (no raw markdown). */
@Composable
fun MakeScreen(app: AppState) {
    val c = K.c
    val docs by app.store.docs.collectAsState()
    var f by remember { mutableStateOf<DocKind?>(null) }
    val filters = listOf(null to S.makeAll(), DocKind.Doc to S.makeDocs(), DocKind.Table to S.makeTables(), DocKind.Checklist to S.makeChecklists(), DocKind.Draft to S.makeDrafts(), DocKind.Brief to S.makeBriefs())
    val shown = docs.filter { f == null || it.kind == f }.sortedByDescending { it.updated }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = belowTabBar()), verticalArrangement = Arrangement.spacedBy(Space.x3)) {
        item { ScreenTitle(S.tabMake()) }
        item { FadeEdgeRow { Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) { filters.forEach { (k, l) -> KChip(l, selected = f == k, tone = if (f == k) ChipTone.Primary else ChipTone.Neutral, onClick = { f = k }) } } } }
        if (shown.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = Space.x8), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascot(MascotState.Idle, 64.dp); Spacer(Modifier.height(Space.x3)); Text(S.emptyMake(), style = K.t.title2, color = c.ink); Text(S.emptyMakeSub(), style = K.t.body, color = c.inkSoft)
            }
        }
        items(shown, key = { it.id }) { d ->
            KCard(Modifier.fillMaxWidth(), onClick = { app.openDoc = d.id }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconLabel(kindIcon(d.kind), kindLabel(d.kind), c.accentAI); Spacer(Modifier.weight(1f)); Text(dayTime(d.updated), style = K.t.caption, color = c.inkFaint)
                }
                Spacer(Modifier.height(Space.x1))
                Text(d.title, style = K.t.bodyStrong.forText(d.title), color = c.ink, maxLines = 1)
                val p = MdText.preview(d.md, 160)
                Text(p, style = K.t.body.forText(p), color = c.inkSoft, maxLines = 2)
            }
        }
    }
}

fun kindIcon(k: DocKind) = when (k) { DocKind.Doc -> Lucide.fileText; DocKind.Table -> Lucide.table; DocKind.Checklist -> Lucide.listChecks; DocKind.Draft -> Lucide.filePen; DocKind.Brief -> Lucide.newspaper }
fun kindLabel(k: DocKind) = when (k) { DocKind.Doc -> S.makeDocs(); DocKind.Table -> S.makeTables(); DocKind.Checklist -> S.makeChecklists(); DocKind.Draft -> S.makeDrafts(); DocKind.Brief -> S.makeBriefs() }

/** A document: rendered markdown with numbers linked to sources; Edit, Share, Export PDF / DOCX / MD; tick checklists. */
@Composable
fun DocView(app: AppState, id: String, onClose: () -> Unit) {
    val c = K.c
    val docs by app.store.docs.collectAsState()
    val d = docs.firstOrNull { it.id == id } ?: run { onClose(); return }
    var editing by remember(id) { mutableStateOf(false) }; var text by remember(id) { mutableStateOf(d.md) }
    fun shareFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(app.ctx, app.ctx.packageName + ".files", file)
        app.launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        app.toast(S.exported(file.name))
    }
    SubPage(d.title, onClose) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            if (editing) KButton(S.save(), { app.store.putDoc(d.copy(md = text, updated = Store.now())); editing = false }, icon = Lucide.check)
            else KButton(S.edit(), { text = d.md; editing = true }, kind = BtnKind.Secondary, icon = Lucide.pencil)
            IconBtn(Lucide.share2, S.share(), { app.share(d.title + "\n\n" + MdText.strip(d.md)) })
        }
        Spacer(Modifier.height(Space.x2))
        FadeEdgeRow { Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            KChip(S.export() + " PDF", icon = Lucide.download, onClick = { shareFile(Exporter.pdf(app.ctx, d), "application/pdf") })
            KChip(S.export() + " DOCX", icon = Lucide.download, onClick = { shareFile(Exporter.docx(app.ctx, d), "application/vnd.openxmlformats-officedocument.wordprocessingml.document") })
            KChip(S.export() + " MD", icon = Lucide.download, onClick = { shareFile(Exporter.md(app.ctx, d), "text/markdown") })
        } }
        Spacer(Modifier.height(Space.x4))
        if (editing) KInput(text, { text = it }, S.edit(), Modifier.fillMaxWidth(), singleLine = false, maxLines = 40)
        else Markdown(d.md, sources = d.sources, onToggle = { nth, checked -> app.store.putDoc(d.copy(md = toggleCheck(d.md, nth, checked), updated = Store.now())) })
        if (d.sources.isNotEmpty()) { Spacer(Modifier.height(Space.x4)); SourceChips(d.sources) { app.k.bridge.open(it.url) } }
    }
}

/** Tick the [nth] checklist box (outside code fences) in [md]. */
fun toggleCheck(md: String, nth: Int, checked: Boolean): String {
    var fence = false; var i = 0; val box = Regex("^(\\s*(?:[-*+]|\\d+[.)])\\s+)\\[( |x|X)]")
    return md.lines().joinToString("\n") { l ->
        if (l.trimStart().startsWith("```")) { fence = !fence; l }
        else if (!fence && box.containsMatchIn(l)) { val out = if (i == nth) box.find(l)!!.let { m -> m.groupValues[1] + (if (checked) "[x]" else "[ ]") + l.substring(m.range.last + 1) } else l; i++; out }
        else l
    }
}
