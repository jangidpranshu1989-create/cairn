package app.cairn.chat.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.data.Chat
import app.cairn.chat.data.Msg
import app.cairn.chat.data.Source
import kotlinx.coroutines.delay

private val devanagari = Regex("[\\u0900-\\u097F]")

private fun secs(s: Int) = if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"

/**
 * Gemini-style live reasoning panel. While Cairn works it shows a shimmering status with
 * an elapsed timer and a vertical timeline of steps (newest bright, older ones faded) plus
 * the sites it is reading. When the answer starts it folds into "Thought for 8s".
 */
@Composable
fun ThinkingPanel(m: Msg) {
    val working = m.streaming && m.content.isBlank() && m.images.isEmpty() && m.arts.isEmpty()
    val steps = m.steps.toList()
    val hasSteps = steps.isNotEmpty()
    if (!working && !hasSteps && m.thoughtMs < 3000) return

    var userOpen by remember(m.key) { mutableStateOf<Boolean?>(null) }
    val expanded = userOpen ?: working
    val still = LocalInspectionMode.current

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(working) { while (working && !still) { now = System.currentTimeMillis(); delay(1000) } }
    val elapsed = when {
        working && m.startedAt > 0 -> ((now - m.startedAt) / 1000).toInt().coerceAtLeast(0)
        else -> (m.thoughtMs / 1000).toInt()
    }
    val hindi = remember(m.key) {
        val i = Chat.messages.indexOf(m)
        Chat.messages.getOrNull(i - 1)?.content?.let { devanagari.containsMatchIn(it) } ?: false
    }
    val running = steps.lastOrNull { it.state == "run" }
    val phrases = if (hindi) listOf("इस पर गहराई से सोचा जा रहा है", "बात समझी जा रही है", "जवाब तैयार हो रहा है")
                  else listOf("Thinking", "Thinking it through", "Putting it together")
    val label = when {
        working && running != null -> running.label
        working -> phrases[(elapsed / 5) % phrases.size]
        hasSteps -> (if (hindi) "${secs(elapsed.coerceAtLeast(1))} तक सोचा" else "Thought for ${secs(elapsed.coerceAtLeast(1))}") +
            " · ${steps.size} step${if (steps.size == 1) "" else "s"}"
        else -> if (hindi) "${secs(elapsed)} तक सोचा" else "Thought for ${secs(elapsed)}"
    }

    Column(Modifier.padding(bottom = 12.dp).animateContentSize(tween(220))) {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp))
                .clickable(enabled = hasSteps || m.sources.isNotEmpty(), interactionSource = remember { MutableInteractionSource() }, indication = null) { userOpen = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spark(working && !still)
            Spacer(Modifier.width(9.dp))
            if (working) Shimmer(label) else Text(label, color = C.muted, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (working && elapsed >= 2) Text("  ${secs(elapsed)}", color = C.faint, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            if (hasSteps || m.sources.isNotEmpty()) {
                Spacer(Modifier.width(2.dp))
                Icon(Ic.ChevronRight, null, Modifier.size(15.dp).rotate(if (expanded) 90f else 0f), tint = C.faint)
            }
        }
        AnimatedVisibility(expanded && hasSteps, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Timeline(m, working)
        }
        AnimatedVisibility(expanded && m.sources.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Reading(m.sources.toList(), working, hindi)
        }
    }
}

@Composable
private fun Spark(spin: Boolean) {
    val t = rememberInfiniteTransition(label = "spark")
    val rot = if (spin) t.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "r").value else 0f
    val pulse = if (spin) t.animateFloat(.82f, 1.08f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p").value else 1f
    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        Icon(Ic.Sparkle, null, Modifier.size(16.dp).graphicsLayer { rotationZ = rot; scaleX = pulse; scaleY = pulse }, tint = C.agent)
    }
}

@Composable
private fun Timeline(m: Msg, working: Boolean) {
    val steps = m.steps.toList()
    val lineTop = C.line2; val lineEnd = C.agent.copy(alpha = if (working) .55f else .2f)
    Column(
        Modifier.padding(start = 4.dp, top = 12.dp).drawBehind {
            val x = 5.dp.toPx()
            drawLine(Brush.verticalGradient(listOf(lineTop.copy(alpha = .25f), lineTop, lineEnd)), Offset(x, 9.dp.toPx()), Offset(x, size.height - 9.dp.toPx()), 1.5.dp.toPx())
        },
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        steps.forEachIndexed { i, s ->
            val current = s.state == "run"
            val distance = steps.lastIndex - i
            val alpha = when {
                !working -> .9f
                current || distance == 0 -> 1f
                distance == 1 -> .62f
                else -> .38f
            }
            Row(Modifier.graphicsLayer { this.alpha = alpha }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(C.bg), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(if (current) 8.dp else 6.dp).clip(CircleShape).background(when (s.state) { "error" -> C.err; "run" -> C.agent; else -> C.muted }))
                }
                Spacer(Modifier.width(12.dp))
                Text(s.label + (s.error?.let { " — $it" } ?: ""),
                    color = if (current) C.text else C.muted, fontSize = 13.5.sp, lineHeight = 18.sp,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Reading(sources: List<Source>, working: Boolean, hindi: Boolean) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(
            when { hindi -> "${sources.size} साइट्स पढ़ी जा रही हैं"; working -> "Reading ${sources.size} site${if (sources.size == 1) "" else "s"}"; else -> "Read ${sources.size} site${if (sources.size == 1) "" else "s"}" },
            color = C.faint, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(sources, key = { it.url }) { s -> MiniSource(s) }
        }
    }
}

@Composable
private fun MiniSource(s: Source) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.width(196.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp))
        .clickable { openLink(ctx, s.url) }.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Favicon(s.url, 16.dp)
            Spacer(Modifier.width(7.dp))
            Text(s.site.ifBlank { siteName(s.url) }, color = C.muted, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(s.title, color = C.text, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Site icon with a lettered fallback, so a source card never shows an empty hole. */
@Composable
fun Favicon(url: String, size: androidx.compose.ui.unit.Dp) {
    val host = siteName(url)
    val letter = host.firstOrNull()?.uppercaseChar()?.toString() ?: "•"
    val fallback: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(C.agentSoft), contentAlignment = Alignment.Center) {
            Text(letter, color = C.agent, fontSize = (size.value * .58f).sp, fontWeight = FontWeight.Bold)
        }
    }
    if (host.isBlank()) Box(Modifier.size(size).clip(CircleShape)) { fallback() }
    else NetImage("https://www.google.com/s2/favicons?domain=$host&sz=64", Modifier.size(size).clip(CircleShape).background(C.surface2),
        placeholder = fallback, failed = fallback)
}


/**
 * Gemini-style "Cairn is on the page" card: a live screenshot of the latest page it opened or clicked,
 * with the site, title and what it just did ("Clicked “Pricing”"). Earlier pages sit as small chips.
 */
@Composable
fun BrowsePreview(m: Msg, open: (String) -> Unit) {
    val pages = m.pages.toList()
    val cur = pages.lastOrNull() ?: return
    val live = m.streaming && m.content.isBlank()
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(shape).background(C.surface).border(1.dp, C.line, shape).clickable { open(cur.url) }) {
        Box(Modifier.fillMaxWidth().height(186.dp).background(C.surface3)) {
            if (cur.shot.isNotBlank()) androidx.compose.runtime.key(cur.shot) {
                NetImage(app.cairn.chat.data.Api.abs(cur.shot), Modifier.matchParentSize(), scale = androidx.compose.ui.layout.ContentScale.Crop,
                    alignment = Alignment.TopCenter, placeholder = { ShimmerBox() }, failed = { PageFallback(cur) })
            } else PageFallback(cur)
            // Soft fade so the caption reads on any page.
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp).background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, C.surface))))
            Row(Modifier.align(Alignment.TopStart).padding(10.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .62f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (live) {
                    val a = rememberInfiniteTransition(label = "dot").animateFloat(.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "d").value
                    Box(Modifier.size(7.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFF4ADE80)))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (live) "Live" else "Visited", color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Favicon(cur.url, 18.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(cur.title.ifBlank { siteName(cur.url) }, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(actionLine(cur), color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Ic.OpenInNew, "Open page", Modifier.size(16.dp), tint = C.faint)
        }
        if (pages.size > 1) LazyRow(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(pages.dropLast(1).asReversed()) { p ->
                Row(Modifier.clip(CircleShape).background(C.surface2).clickable { open(p.url) }.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Favicon(p.url, 12.dp); Spacer(Modifier.width(6.dp))
                    Text(p.title.ifBlank { siteName(p.url) }.take(28), color = C.muted, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

private fun actionLine(p: app.cairn.chat.data.PageView): String {
    val host = siteName(p.url)
    return when (p.action) {
        "click" -> if (p.target.isNotBlank()) "Clicked “${p.target}” · $host" else "Followed a link · $host"
        "search" -> if (p.target.isNotBlank()) "Searched “${p.target}” · $host" else "Searched · $host"
        "back" -> "Went back · $host"
        else -> "Opened $host"
    }
}

@Composable
private fun PageFallback(p: app.cairn.chat.data.PageView) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(C.surface2, C.surface3))), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Favicon(p.url, 34.dp)
            Spacer(Modifier.height(8.dp))
            Text(siteName(p.url), color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
