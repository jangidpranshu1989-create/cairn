package app.cairn.study.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.study.StudyApp

fun toast(msg: String) = Toast.makeText(StudyApp.app, msg, Toast.LENGTH_SHORT).show()

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = P.surface, pad: Dp = 18.dp, border: Color = Color.Transparent, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(28.dp)).background(color).border(if (border == Color.Transparent || border == P.line) 0.dp else 1.5.dp, border, RoundedCornerShape(28.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad),
        content = content,
    )
}

@Composable
fun GlowCard(modifier: Modifier = Modifier, a: Color, b: Color, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(30.dp)).background(Brush.linearGradient(listOf(a, b)))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(20.dp),
        content = content,
    )
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onBack != null) IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, bg = P.surface, size = 44.dp) else Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp), color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = P.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit, tint: Color = P.text, bg: Color = Color.Transparent, size: Dp = 42.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(size * 0.52f))
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, selected: Boolean = false, color: Color = P.accent, icon: ImageVector? = null, onClick: (() -> Unit)? = null) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(if (selected) (if (color == P.accent) P.ink else color.copy(alpha = 0.18f)) else P.surface)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (selected) (if (color == P.accent) P.onInk else color) else P.text
        if (icon != null) { Icon(icon, null, tint = if (selected) fg else P.muted, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1)
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = P.ink, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(if (enabled) color else P.surface3).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(P.surface2).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, tint = P.text, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = P.text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp), color = P.text, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) Text(action, style = MaterialTheme.typography.labelMedium, color = P.muted, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(6.dp))
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(P.lilac), contentAlignment = Alignment.Center) { Icon(icon, null, tint = P.onPastel, modifier = Modifier.size(36.dp)) }
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = P.text)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = P.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) { Spacer(Modifier.height(16.dp)); PrimaryButton(action, onClick = onAction) }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, singleLine: Boolean = true, number: Boolean = false, minLines: Int = 1) {
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine, minLines = minLines,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = P.accent, unfocusedBorderColor = Color.Transparent, focusedContainerColor = P.surface2, unfocusedContainerColor = P.surface2, focusedTextColor = P.text, unfocusedTextColor = P.text, focusedLabelColor = P.accent, unfocusedLabelColor = P.muted, cursorColor = P.accent),
    )
}

@Composable
fun Ring(progress: Float, modifier: Modifier = Modifier, color: Color = P.accent, track: Color = P.surface3, stroke: Dp = 8.dp, content: @Composable () -> Unit = {}) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val s = stroke.toPx(); val inset = s / 2
            drawArc(track, 0f, 360f, false, topLeft = androidx.compose.ui.geometry.Offset(inset, inset), size = androidx.compose.ui.geometry.Size(size.width - s, size.height - s), style = Stroke(s))
            drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, topLeft = androidx.compose.ui.geometry.Offset(inset, inset), size = androidx.compose.ui.geometry.Size(size.width - s, size.height - s), style = Stroke(s, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun Bar(progress: Float, modifier: Modifier = Modifier, color: Color = P.accent) {
    Box(modifier.height(8.dp).clip(RoundedCornerShape(4.dp)).background(P.surface3)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
    }
}

@Composable
fun Confirm(title: String, body: String, yes: String = "Delete", onDismiss: () -> Unit, onYes: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = P.surface, shape = RoundedCornerShape(30.dp), title = { Text(title, color = P.text) }, text = { Text(body, color = P.muted) },
        confirmButton = { TextButton(onClick = { onYes(); onDismiss() }) { Text(yes, color = P.err, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = P.muted) } })
}

@Composable
fun FormDialog(title: String, ok: String = "Save", onDismiss: () -> Unit, onOk: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = P.surface, shape = RoundedCornerShape(30.dp), title = { Text(title, color = P.text) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content) },
        confirmButton = { TextButton(onClick = onOk) { Text(ok, color = P.onInk, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).background(P.ink).padding(horizontal = 16.dp, vertical = 8.dp)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = P.muted) } })
}

fun pctColor(pct: Double, p: Palette): Color = when { pct >= 80 -> p.ok; pct >= 60 -> p.accent; pct >= 40 -> p.warn; else -> p.err }

val ContentPad = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp)

/** Black circle with a diagonal arrow, the "open" affordance on pastel tiles. */
@Composable
fun ArrowCircle(modifier: Modifier = Modifier, size: Dp = 40.dp, onClick: (() -> Unit)? = null) {
    Box(modifier.size(size).clip(CircleShape).background(P.ink).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.NorthEast, null, tint = P.onInk, modifier = Modifier.size(size * 0.45f))
    }
}

/** Pastel stat tile: label, big number, unit and an arrow button. */
@Composable
fun StatTile(label: String, value: String, unit: String, color: Color, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(color).clickable(onClick = onClick).padding(14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = P.onPastel, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.NorthEast, null, tint = P.onPastel, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = P.onPastel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = P.onPastel, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text(unit, style = MaterialTheme.typography.labelMedium, color = P.onPastel.copy(alpha = 0.6f), modifier = Modifier.padding(bottom = 5.dp), maxLines = 1)
        }
    }
}
