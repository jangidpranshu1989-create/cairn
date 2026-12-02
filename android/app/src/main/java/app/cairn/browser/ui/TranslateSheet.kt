package app.cairn.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.browser.agent.Agent
import app.cairn.browser.browser.Browser
import app.cairn.browser.browser.Translator
import app.cairn.browser.data.Prefs

/**
 * Translate this page into any of 45+ languages. Recent / phone languages are on top, the rest can be searched.
 * "Hinglish" is translated by Cairn's AI; every other language uses the fast translation engine.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslateSheet() {
    if (!Ui.translatePicker) return
    val tab = Browser.current ?: run { Ui.translatePicker = false; return }
    var query by remember { mutableStateOf("") }
    val phone = remember { java.util.Locale.getDefault().language.let { l -> Translator.LANGS.firstOrNull { it.second == l }?.first } }
    val top = remember { listOfNotNull(Prefs.translateTo.ifBlank { null }, phone, "Hindi", "English").distinct() }
    val all = remember { Translator.LANGS.map { it.first } + "Hinglish" }
    val shown = if (query.isBlank()) top + all.filter { it !in top } else all.filter { it.contains(query.trim(), ignoreCase = true) }
    fun pick(l: String) { Ui.translatePicker = false; Ui.assistant = true; Agent.translate(l) }
    ModalBottomSheet(onDismissRequest = { Ui.translatePicker = false }, containerColor = C.surface, scrimColor = C.scrim,
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(C.line2)) }) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp).fillMaxHeight(.8f)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Translate, null, tint = C.agent, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Translate page", color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(tab.title.ifBlank { tab.host }, color = C.faint, fontSize = 12.5.sp, maxLines = 1)
                }
                if (tab.translated != null) TextButton(onClick = { Ui.translatePicker = false; tab.translated = null; Browser.reload(tab) }) { Text("Show original", color = C.agent) }
            }
            OutlinedTextField(query, { query = it }, placeholder = { Text("Search 45+ languages", color = C.faint) }, singleLine = true,
                leadingIcon = { Icon(Ic.Search, null, tint = C.faint) }, colors = fieldColors(), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
            LazyColumn(Modifier.fillMaxWidth()) {
                if (query.isBlank()) item { SectionLabel("Suggested", Modifier.padding(start = 20.dp, top = 8.dp, bottom = 2.dp)) }
                items(shown, key = { it }) { l ->
                    val i = shown.indexOf(l)
                    if (query.isBlank() && i == top.size) SectionLabel("All languages", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 2.dp))
                    Row(Modifier.fillMaxWidth().clickable { pick(l) }.padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(l, color = C.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        if (tab.translated == l) Icon(Ic.Check, null, tint = C.agent, modifier = Modifier.size(18.dp))
                        else if (l == "Hinglish") Text("AI", color = C.faint, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}
