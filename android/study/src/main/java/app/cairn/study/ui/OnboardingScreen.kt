package app.cairn.study.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cairn.study.data.Repo

/** First-run welcome: two quick steps, then straight into the app. */
@Composable
fun OnboardingScreen(done: () -> Unit) {
    val p = P
    var step by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf(Repo.prefs.name) }
    var grade by remember { mutableStateOf(Repo.prefs.grade) }
    var board by remember { mutableStateOf(Repo.prefs.board) }
    fun finish() { Repo.prefs.name = name.trim(); Repo.prefs.grade = grade; Repo.prefs.board = board; done() }

    Box(Modifier.fillMaxSize().background(p.lilac)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 22.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                repeat(2) { i -> Box(Modifier.padding(end = 6.dp).width(if (i == step) 26.dp else 14.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(if (i == step) p.ink else p.ink.copy(alpha = 0.25f))) }
                Spacer(Modifier.weight(1f))
                Text("Skip", style = MaterialTheme.typography.labelLarge, color = p.onPastel, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { finish() }.padding(8.dp))
            }
            AnimatedContent(step, Modifier.weight(1f), label = "ob", transitionSpec = { fadeIn() togetherWith fadeOut() }) { s ->
                if (s == 0) Welcome() else Profile(name, { name = it }, grade, { grade = it }, board, { board = it })
            }
            // Bottom control: back circle + "Get started" pill like the reference
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(p.ink).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape).clickable(enabled = step > 0) { step-- }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = if (step > 0) Color.White else Color.White.copy(alpha = 0.3f))
                }
                Spacer(Modifier.width(8.dp))
                Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).clickable { if (step == 0) step = 1 else finish() }.padding(end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(CircleShape).background(p.lilac), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MenuBook, null, tint = p.onPastel) }
                    Spacer(Modifier.width(14.dp))
                    Text(if (step == 0) "Get started" else "Let's study", style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f))
                    Text("›››", style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun Welcome() {
    val p = P
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(36.dp))
        // Tilted title card with corner handles
        Box(Modifier.rotate(-7f)) {
            Column(Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)).padding(horizontal = 22.dp, vertical = 16.dp)) {
                Text("Welcome", style = MaterialTheme.typography.displayMedium, color = p.onPastel)
                Text("to Smart", style = MaterialTheme.typography.displayMedium, color = p.onPastel)
                Text("Study", style = MaterialTheme.typography.displayMedium, color = p.onPastel, modifier = Modifier.background(p.lemon).padding(horizontal = 8.dp))
            }
            listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomStart, Alignment.BottomEnd).forEach { a ->
                Box(Modifier.align(a).offset(x = if (a == Alignment.TopStart || a == Alignment.BottomStart) (-6).dp else 6.dp, y = if (a == Alignment.TopStart || a == Alignment.TopEnd) (-6).dp else 6.dp).size(12.dp).clip(RoundedCornerShape(3.dp)).background(Color.White))
            }
        }
        Spacer(Modifier.height(44.dp))
        // Illustration: stacked feature bubbles
        Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(240.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)))
            Box(Modifier.size(150.dp).clip(CircleShape).background(p.ink), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.School, null, tint = p.lemon, modifier = Modifier.size(78.dp)) }
            Bubble(Icons.Rounded.LocalFireDepartment, p.lemon, Modifier.align(Alignment.TopStart).offset(x = 10.dp, y = 16.dp))
            Bubble(Icons.Rounded.Style, p.pink, Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = 34.dp))
            Bubble(Icons.Rounded.AutoAwesome, Color.White, Modifier.align(Alignment.BottomEnd).offset(x = (-20).dp, y = (-10).dp))
        }
        Spacer(Modifier.weight(1f))
        Text("Notes, flashcards, exams, streaks and Guru, your AI teacher, all in one place.", style = MaterialTheme.typography.bodyLarge, color = p.onPastel.copy(alpha = 0.75f), modifier = Modifier.padding(horizontal = 12.dp, vertical = 20.dp))
    }
}

@Composable
private fun Bubble(icon: androidx.compose.ui.graphics.vector.ImageVector, bg: Color, modifier: Modifier) {
    Box(modifier.size(62.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) { Icon(icon, null, tint = P.onPastel, modifier = Modifier.size(30.dp)) }
}

@Composable
private fun Profile(name: String, onName: (String) -> Unit, grade: String, onGrade: (String) -> Unit, board: String, onBoard: (String) -> Unit) {
    val p = P
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 30.dp)) {
        Text("A little about you", style = MaterialTheme.typography.displaySmall, color = p.onPastel)
        Text("Guru uses this to give the right advice for your class and board.", style = MaterialTheme.typography.bodyMedium, color = p.onPastel.copy(alpha = 0.7f), modifier = Modifier.padding(top = 6.dp, bottom = 22.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Color.White).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Field(name, onName, "Your name")
            Text("Class", style = MaterialTheme.typography.labelLarge, color = Light.text)
            Chips(listOf("Class 8", "Class 9", "Class 10", "Class 11", "Class 12", "College"), grade, onGrade)
            Text("Board / exam", style = MaterialTheme.typography.labelLarge, color = Light.text)
            Chips(listOf("CBSE", "ICSE", "State board", "JEE", "NEET", "Other"), board, onBoard)
        }
    }
}

@Composable
private fun Chips(options: List<String>, value: String, onPick: (String) -> Unit) {
    val p = P
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { o ->
                    val sel = o == value
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (sel) p.ink else Light.surface2).clickable { onPick(o) }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                        Text(o, style = MaterialTheme.typography.labelLarge, color = if (sel) Color.White else Light.text, maxLines = 1)
                    }
                }
            }
        }
    }
}
