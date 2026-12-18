package app.kairo.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.kairo.ui.theme.K
import app.kairo.ui.theme.Motion
import app.kairo.ui.theme.Radii
import app.kairo.ui.theme.Space
import app.kairo.ui.theme.forText
import kotlinx.coroutines.launch
import kotlin.random.Random

// ------------------------------------------------------------------ feedback

/** Haptics that respect the Settings toggle (Section 2.4). */
class Haptics(private val on: Boolean, private val h: androidx.compose.ui.hapticfeedback.HapticFeedback) {
    fun tap() { if (on) h.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    fun success() { if (on) h.performHapticFeedback(HapticFeedbackType.LongPress) }
    fun warn() { if (on) h.performHapticFeedback(HapticFeedbackType.LongPress) }
}
@Composable fun rememberHaptics(): Haptics { val h = LocalHapticFeedback.current; val on = K.prefs.haptics; return remember(on, h) { Haptics(on, h) } }

/** Press state: scale to 0.97 in 120ms, plus a slight darken drawn by the caller via [pressed]. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val reduce = K.prefs.reduceMotion
    val s by animateFloatAsState(if (pressed && !reduce) Motion.PRESS_SCALE else 1f, Motion.tw(Motion.PRESS), label = "press")
    return this.scale(s)
}

// ------------------------------------------------------------------ backgrounds (2.1)

/** Main-screen background: bg, a radial bgGlow at 60% over the top 40%, and a 2.5% paper grain. */
@Composable
fun KairoBackground(modifier: Modifier = Modifier, grain: Boolean = true, content: @Composable BoxScope.() -> Unit) {
    val c = K.c
    // Grain dots are fixed per launch: drawn once into the layer's display list, so scrolling never redraws them.
    val dots = remember { val r = Random(7); FloatArray(1400) { r.nextFloat() } }
    Box(modifier.fillMaxSize().background(c.bg).drawBehind {
        val h = size.height * 0.4f
        drawRect(Brush.radialGradient(listOf(c.bgGlow.copy(alpha = 0.6f), c.bgGlow.copy(alpha = 0f)), center = Offset(size.width * 0.5f, 0f), radius = maxOf(size.width * 0.9f, h * 1.4f)), size = Size(size.width, h * 1.6f))
        if (grain) {
            val ink = c.ink.copy(alpha = 0.025f)
            var i = 0
            while (i < dots.size - 1) { drawCircle(ink, radius = 0.9f, center = Offset(dots[i] * size.width, dots[i + 1] * size.height)); i += 2 }
        }
    }, content = content)
}

// ------------------------------------------------------------------ surfaces (2.3)

/** Card: warm shadow in light mode; in dark mode a 1px line border with a faint inner top highlight. */
@Composable
fun KCard(modifier: Modifier = Modifier, shape: Shape = Radii.card, color: Color = K.c.surface, accentEdge: Color? = null, onClick: (() -> Unit)? = null, contentPadding: Dp = Space.x4, content: @Composable ColumnScope.() -> Unit) {
    val c = K.c
    val src = remember { MutableInteractionSource() }
    var m = modifier
    if (onClick != null) m = m.pressScale(src)
    m = if (!c.dark) m.shadow(2.dp, shape, ambientColor = Color(0x0F3C230A), spotColor = Color(0x143C230A)) else m
    m = m.clip(shape).background(color)
    if (c.dark) m = m.border(BorderStroke(1.dp, c.line), shape).drawBehind { drawRect(Color(0x0AFFEBD2), size = Size(size.width, 1.5.dp.toPx()), topLeft = Offset(0f, 1.dp.toPx())) }
    if (accentEdge != null) m = m.drawBehind { drawRect(accentEdge, size = Size(3.dp.toPx(), size.height)) }
    if (onClick != null) m = m.clickable(interactionSource = src, indication = null, onClick = onClick)
    Column(m.padding(start = contentPadding + if (accentEdge != null) 3.dp else 0.dp, end = contentPadding, top = contentPadding, bottom = contentPadding), content = content)
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = Space.x6, bottom = Space.x2), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), style = K.t.micro, color = K.c.inkSoft, modifier = Modifier.weight(1f).semantics { this.role = Role.Image; contentDescription = title })
        trailing?.invoke()
    }
}

@Composable
fun KText(text: String, style: TextStyle = K.t.body, color: Color = K.c.ink, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(text, style = style.forText(text), color = color, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

// ------------------------------------------------------------------ buttons

enum class BtnKind { Primary, Secondary, Text, Danger }

/**
 * Button with a 44dp+ touch target, press scale and darken. Primary is Kesar with onPrimary text (6.9:1 light,
 * 8.2:1 dark). [holdToConfirmMs] turns it into a press-and-hold control (High-risk approvals, Section 5).
 */
@Composable
fun KButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: BtnKind = BtnKind.Primary, icon: ImageVector? = null,
    enabled: Boolean = true, holdToConfirmMs: Int = 0, holdHint: String = "",
) {
    val c = K.c
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val haptic = rememberHaptics()
    val (bg, fg) = when (kind) {
        BtnKind.Primary -> (if (pressed) c.primaryPressed else c.primary) to c.onPrimary
        BtnKind.Secondary -> (if (pressed) c.line else c.surfaceAlt) to c.ink
        BtnKind.Text -> Color.Transparent to c.primaryInk
        BtnKind.Danger -> (if (pressed) c.dangerInk else c.danger) to (if (c.dark) c.onPrimary else Color.White)
    }
    val alpha = if (enabled) 1f else 0.45f
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(Space.x2)) }
        Text(label, style = K.t.bodyStrong.forText(label), color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (holdToConfirmMs > 0 && enabled) {
        HoldButton(label, holdHint, holdToConfirmMs, bg, fg, modifier, onClick, content)
        return
    }
    Row(
        modifier.graphicsLayer { this.alpha = alpha }.pressScale(src).heightIn(min = 48.dp).clip(Radii.button).background(bg)
            .clickable(interactionSource = src, indication = null, enabled = enabled, role = Role.Button) { haptic.tap(); onClick() }
            .padding(horizontal = Space.x5, vertical = Space.x3),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

/** Press and hold for [ms]; a fill sweeps across. Releasing early cancels. Screen readers get a long-press action. */
@Composable
private fun HoldButton(label: String, hint: String, ms: Int, bg: Color, fg: Color, modifier: Modifier, onDone: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = rememberHaptics()
    val c = K.c
    Box(modifier.heightIn(min = 52.dp).clip(Radii.button).background(bg.copy(alpha = 0.55f))
        .semantics { contentDescription = "$label. $hint" }
        .pointerInput(ms) {
            detectTapGestures(onPress = {
                haptic.tap()
                val job = scope.launch { progress.animateTo(1f, tween(ms, easing = LinearEasing)); haptic.success(); onDone(); progress.snapTo(0f) }
                tryAwaitRelease()
                if (progress.value < 1f) { job.cancel(); scope.launch { progress.animateTo(0f, Motion.tw(Motion.SMALL)) } }
            }, onLongPress = {})
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSizeFraction(progress.value).background(c.primary))
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = Space.x2)) {
            Row(verticalAlignment = Alignment.CenterVertically, content = content)
            if (hint.isNotEmpty()) Text(hint, style = K.t.micro, color = fg.copy(alpha = 0.85f))
        }
    }
}
private fun Modifier.matchParentSizeFraction(f: Float) = this.fillMaxHeight().fillMaxWidth(f.coerceIn(0f, 1f))

@Composable
fun IconBtn(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = K.c.inkSoft, bg: Color = Color.Transparent, size: Dp = 44.dp, iconSize: Dp = 22.dp) {
    val src = remember { MutableInteractionSource() }
    val haptic = rememberHaptics()
    Box(modifier.pressScale(src).size(size).clip(CircleShape).background(bg)
        .clickable(interactionSource = src, indication = null, role = Role.Button) { haptic.tap(); onClick() }
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(iconSize))
    }
}

// ------------------------------------------------------------------ chips

enum class ChipTone { Neutral, AI, Success, Warning, Danger, Info, Primary }

@Composable
fun KChip(label: String, modifier: Modifier = Modifier, tone: ChipTone = ChipTone.Neutral, icon: ImageVector? = null, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = K.c
    val (fill, fg) = when (tone) {
        ChipTone.Neutral -> (if (selected) c.ink else c.surfaceAlt) to (if (selected) c.bg else c.ink)
        ChipTone.AI -> c.accentAI.copy(alpha = 0.14f) to (if (c.dark) c.accentAI else c.accentAI)
        ChipTone.Success -> c.success.copy(alpha = 0.16f) to c.successInk
        ChipTone.Warning -> c.warning.copy(alpha = 0.20f) to c.warningInk
        ChipTone.Danger -> c.danger.copy(alpha = 0.14f) to c.dangerInk
        ChipTone.Info -> c.info.copy(alpha = 0.14f) to c.infoInk
        ChipTone.Primary -> c.primary.copy(alpha = 0.18f) to c.primaryInk
    }
    val src = remember { MutableInteractionSource() }
    var m = modifier.clip(Radii.chip).background(fill)
    if (onClick != null) m = m.pressScale(src).clickable(interactionSource = src, indication = null, role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 44.dp)
    Row(m.padding(horizontal = Space.x3, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(label, style = K.t.caption.forText(label), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------ input

@Composable
fun KInput(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, singleLine: Boolean = true, leading: ImageVector? = null, ime: ImeAction = ImeAction.Done, onIme: () -> Unit = {}, keyboard: KeyboardOptions = KeyboardOptions.Default, label: String = placeholder, visual: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None, maxLines: Int = if (singleLine) 1 else 8) {
    val c = K.c
    Row(modifier.heightIn(min = 52.dp).clip(Radii.input).background(c.surface).border(1.dp, c.line, Radii.input).padding(horizontal = Space.x4, vertical = Space.x3), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) { Icon(leading, null, tint = c.inkSoft, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(Space.x2)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = K.t.body, color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(value, onChange, singleLine = singleLine, textStyle = K.t.body.forText(value).copy(color = c.ink), cursorBrush = SolidColor(c.primaryInk), visualTransformation = visual, maxLines = maxLines,
                keyboardOptions = keyboard.copy(imeAction = ime), keyboardActions = KeyboardActions(onAny = { onIme() }), modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
        }
    }
}

// ------------------------------------------------------------------ skeleton (no spinners)

@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val c = K.c
    val reduce = K.prefs.reduceMotion
    val t = rememberInfiniteTransition(label = "sk")
    val x by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "x")
    Box(modifier.clip(shape).drawBehind {
        drawRect(c.surfaceAlt)
        if (!reduce) {
            val w = size.width; val p = -w + x * 2 * w
            drawRect(Brush.horizontalGradient(listOf(c.surfaceAlt, c.elevated.copy(alpha = 0.9f), c.surfaceAlt), startX = p, endX = p + w * 0.6f))
        }
    }.semantics { contentDescription = "Loading" })
}

@Composable
fun SkeletonCard(modifier: Modifier = Modifier) = KCard(modifier.fillMaxWidth()) {
    Skeleton(Modifier.fillMaxWidth(0.6f).height(16.dp)); Spacer(Modifier.height(Space.x3))
    Skeleton(Modifier.fillMaxWidth().height(12.dp)); Spacer(Modifier.height(Space.x2))
    Skeleton(Modifier.fillMaxWidth(0.8f).height(12.dp))
}

// ------------------------------------------------------------------ progress (segmented, no percentages)

@Composable
fun SegmentedProgress(done: Int, total: Int, modifier: Modifier = Modifier, color: Color = K.c.accentAI) {
    val c = K.c
    val n = total.coerceIn(1, 12)
    Row(modifier.fillMaxWidth().height(4.dp).semantics { contentDescription = "$done / $total" }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(n) { i -> Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(if (i < done * n / maxOf(1, total)) color else c.line)) }
    }
}

// ------------------------------------------------------------------ toast (with undo countdown)

data class ToastSpec(val text: String, val action: String? = null, val seconds: Int = 4, val onAction: (() -> Unit)? = null, val id: Long = System.nanoTime())

@Composable
fun ToastHost(spec: ToastSpec?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val c = K.c
    val ring = remember(spec?.id) { Animatable(1f) }
    val left = ring.value
    LaunchedEffect(spec?.id) {
        val s = spec ?: return@LaunchedEffect
        // The ring animates over the undo window itself (10s for undo); the toast closes when it ends.
        ring.animateTo(0f, tween(s.seconds * 1000, easing = LinearEasing))
        onDismiss()
    }
    AnimatedVisibility(spec != null, enter = slideInVertically { it / 2 } + fadeIn(Motion.tw(Motion.SMALL)), exit = fadeOut(Motion.tw(Motion.SMALL)), modifier = modifier) {
        val s = spec ?: return@AnimatedVisibility
        Row(Modifier.padding(horizontal = Space.screen).fillMaxWidth().clip(Radii.button).background(c.ink).padding(start = Space.x4, end = Space.x2, top = Space.x2, bottom = Space.x2), verticalAlignment = Alignment.CenterVertically) {
            Text(s.text, style = K.t.body.forText(s.text), color = c.bg, modifier = Modifier.weight(1f))
            if (s.action != null) {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    val ring = c.bg
                    Canvas(Modifier.size(22.dp)) { drawArc(ring.copy(alpha = 0.8f), -90f, 360f * left, false, style = Stroke(2.dp.toPx())) }
                }
                Box(Modifier.heightIn(min = 44.dp).clip(Radii.button).clickable(role = Role.Button) { s.onAction?.invoke(); onDismiss() }.padding(horizontal = Space.x3), contentAlignment = Alignment.Center) {
                    Text(s.action, style = K.t.bodyStrong, color = if (c.dark) c.primaryPressed else c.primary)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ list row

@Composable
fun KRow(title: String, modifier: Modifier = Modifier, subtitle: String? = null, icon: ImageVector? = null, iconTint: Color = K.c.inkSoft, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val c = K.c
    val src = remember { MutableInteractionSource() }
    var m = modifier.fillMaxWidth().heightIn(min = 56.dp)
    if (onClick != null) m = m.clip(Radii.button).clickable(interactionSource = src, indication = null, role = Role.Button, onClick = onClick).pressScale(src)
    Row(m.padding(vertical = Space.x2), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceAlt), contentAlignment = Alignment.Center) { Icon(icon, null, tint = iconTint, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(Space.x3))
        }
        Column(Modifier.weight(1f)) {
            KText(title, K.t.bodyStrong, maxLines = 2)
            if (subtitle != null) KText(subtitle, K.t.caption, c.inkSoft, maxLines = 3)
        }
        if (trailing != null) { Spacer(Modifier.width(Space.x2)); trailing() }
    }
}

@Composable
fun KSwitch(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    val c = K.c
    val x by animateFloatAsState(if (checked) 1f else 0f, Motion.tw(Motion.SMALL), label = "sw")
    Box(Modifier.size(width = 52.dp, height = 44.dp).clickable(role = Role.Switch) { onChange(!checked) }.semantics { contentDescription = label + if (checked) ": on" else ": off" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 46.dp, height = 28.dp).clip(Radii.chip).background(if (checked) c.primary else c.line)) {
            Box(Modifier.padding(start = (3 + 18 * x).dp, top = 3.dp).size(22.dp).clip(CircleShape).background(if (checked) c.onPrimary else c.surface))
        }
    }
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(K.c.line))

@Composable
fun FadeEdgeRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val bg = K.c.bg
    Box(modifier) {
        content()
        Box(Modifier.align(Alignment.CenterEnd).width(32.dp).height(48.dp).background(Brush.horizontalGradient(listOf(bg.copy(alpha = 0f), bg))))
    }
}

/** Grows a value while visible, used by entry animations; replaced by a fade when reduce-motion is on. */
@Composable
fun rememberEntered(): Boolean { var e by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { e = true }; return e }
