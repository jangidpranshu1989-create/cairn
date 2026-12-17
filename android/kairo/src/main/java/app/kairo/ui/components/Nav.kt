package app.kairo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kairo.ui.theme.K
import app.kairo.ui.theme.Motion
import app.kairo.ui.theme.Radii
import app.kairo.ui.theme.Space

data class TabSpec(val key: String, val label: String, val icon: ImageVector, val badge: Int = 0)

/**
 * Floating pill tab bar (Section 3): 64dp high, 16dp side margins, translucent surface with a 1px line border.
 * Active tab: Kesar icon, label and a filled dot. Inactive: inkSoft icon only. Tasks shows a Kesar count badge.
 */
@Composable
fun PillTabBar(tabs: List<TabSpec>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = K.c
    Row(
        modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = Space.x2).fillMaxWidth().height(64.dp)
            .then(if (!c.dark) Modifier.shadow(8.dp, Radii.chip, ambientColor = Color(0x143C230A), spotColor = Color(0x1F3C230A)) else Modifier)
            .clip(Radii.chip).background(c.elevated.copy(alpha = 0.96f)).border(1.dp, c.line, Radii.chip).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        for (t in tabs) {
            val on = t.key == selected
            val tint by animateColorAsState(if (on) c.primaryInk else c.inkSoft, Motion.tw(Motion.SMALL), label = "tab")
            val src = remember { MutableInteractionSource() }
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).pressScale(src)
                    .clickable(interactionSource = src, indication = null, role = Role.Tab) { onSelect(t.key) }
                    .semantics { this.selected = on; contentDescription = t.label + if (t.badge > 0) ", ${t.badge}" else "" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Box {
                    Icon(t.icon, null, tint = tint, modifier = Modifier.size(22.dp))
                    if (t.badge > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-6).dp).size(16.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                        Text(if (t.badge > 9) "9+" else t.badge.toString(), style = K.t.micro.copy(letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified), color = c.onPrimary)
                    }
                }
                if (on) {
                    Text(t.label, style = K.t.micro, color = tint, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.size(4.dp).clip(CircleShape).background(c.primary))
                }
            }
        }
    }
}

/** Bottom sheet: 28dp top radius, warm scrim, drag handle (Section 5 uses it for approvals). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KSheet(onDismiss: () -> Unit, skipPartial: Boolean = true, dismissible: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val c = K.c
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartial, confirmValueChange = { dismissible || it != androidx.compose.material3.SheetValue.Hidden })
    ModalBottomSheet(
        onDismissRequest = { if (dismissible) onDismiss() }, sheetState = state, shape = Radii.sheet, containerColor = c.elevated, scrimColor = c.scrim,
        dragHandle = { Box(Modifier.padding(top = Space.x3, bottom = Space.x2).width(40.dp).height(4.dp).clip(Radii.chip).background(c.line)) },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.screen).padding(bottom = Space.x6).navigationBarsPadding(), content = content)
    }
}
