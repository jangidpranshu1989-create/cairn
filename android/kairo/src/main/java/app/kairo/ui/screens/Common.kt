package app.kairo.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kairo.data.Source
import app.kairo.l10n.L
import app.kairo.l10n.Lang
import app.kairo.ui.components.*
import app.kairo.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun locale(): Locale = when (L.lang) { Lang.English -> Locale.ENGLISH; Lang.Hindi -> Locale("hi", "IN"); Lang.Hinglish -> Locale.ENGLISH }
fun hm(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", locale()))
fun dayTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, h:mm a", locale()))
fun isToday(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate() == java.time.LocalDate.now()

@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, sub: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Space.x4, bottom = Space.x3), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = K.t.display.forText(title), color = K.c.ink, modifier = Modifier.semantics { heading() })
            if (sub != null) Text(sub, style = K.t.body.forText(sub), color = K.c.inkSoft)
        }
        trailing?.invoke()
    }
}

@Composable
fun SubPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.x2, vertical = Space.x2), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.chevronLeft, app.kairo.l10n.S.back(), onBack)
            Text(title, style = K.t.title2.forText(title), color = K.c.ink, modifier = Modifier.semantics { heading() })
        }
        Column(Modifier.fillMaxSize().verticalScrollSafe().padding(horizontal = Space.screen).padding(bottom = belowTabBar()), verticalArrangement = Arrangement.spacedBy(Space.x3), content = content)
    }
}

@Composable fun Modifier.verticalScrollSafe(): Modifier = this.verticalScroll(androidx.compose.foundation.rememberScrollState())

@Composable
fun SourceChips(sources: List<Source>, onOpen: (Source) -> Unit) {
    if (sources.isEmpty()) return
    FadeEdgeRow {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            sources.forEachIndexed { i, s -> KChip("${i + 1} · " + s.domain.ifBlank { s.title.take(24) }, icon = Lucide.globe, onClick = { onOpen(s) }) }
        }
    }
}

@Composable
fun IconLabel(icon: ImageVector, text: String, tint: androidx.compose.ui.graphics.Color = K.c.inkSoft) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Space.x1))
        Text(text, style = K.t.caption.forText(text), color = tint)
    }
}

@Composable
fun Dot(color: androidx.compose.ui.graphics.Color) = Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))

/** A labelled switch row: the whole row toggles, label on the left (KSwitch alone is only the control). */
@Composable
fun SwitchRow(checked: Boolean, onChange: (Boolean) -> Unit, label: String, sub: String? = null) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(label, style = K.t.body.forText(label), color = K.c.ink)
            sub?.let { Text(it, style = K.t.caption.forText(it), color = K.c.inkSoft) }
        }
        app.kairo.ui.components.KSwitch(checked, onChange, label)
    }
}

/**
 * Space to leave under scrolling content so the last item clears the floating tab bar (80dp), the Ask Kairo button
 * (56dp) and the phone's own navigation bar (0dp with gestures, about 48dp with buttons).
 */
@Composable
fun belowTabBar(withFab: Boolean = false): androidx.compose.ui.unit.Dp =
    androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + (if (withFab) 140.dp else 84.dp)
