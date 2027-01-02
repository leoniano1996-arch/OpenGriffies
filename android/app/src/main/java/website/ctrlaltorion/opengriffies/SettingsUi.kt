package website.ctrlaltorion.opengriffies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

internal data class SettingsOption(
    val label: String,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val color: Color? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun SettingsSection(
    title: String,
    summary: String? = null,
    initiallyExpanded: Boolean = false,
    nested: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    val state = if (expanded) tr("Expandido", "Expanded") else tr("Contraído", "Collapsed")
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (nested) CB.background else CB.card)
            .then(if (nested) Modifier else Modifier.border(0.5.dp, CB.line, RoundedCornerShape(12.dp))),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = state }
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = CB.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                modifier = if (summary == null) Modifier.weight(1f) else Modifier)
            if (summary != null) {
                Text(summary, color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = CB.muted,
                modifier = Modifier.size(20.dp),
            )
        }
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides 44.dp,
        ) {
            if (expanded) {
                androidx.compose.material3.ProvideTextStyle(
                    androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 19.sp),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { content() }
                }
            }
        }
    }
}
 
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsDropdown(
    label: String,
    value: String,
    options: List<SettingsOption>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color? = null,
    fill: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f && label.isNotEmpty()
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = if (fill) modifier.fillMaxWidth() else modifier,
    ) {
        val inner: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (color != null) Box(Modifier.size(14.dp).clip(CircleShape).background(color))
                Text(value, color = CB.text, fontSize = 14.sp, lineHeight = 18.sp)
            }
        }
        Column(
            Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled)
                .then(if (fill) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CB.background)
                .border(1.dp, if (expanded) CB.blue else CB.line, RoundedCornerShape(10.dp))
                .semantics { role = Role.DropdownList }
                .alpha(if (enabled) 1f else 0.6f)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.then(if (fill) Modifier.fillMaxWidth() else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (stacked) {
                    Column(Modifier.weight(1f)) {
                        Text(label, color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
                        inner()
                    }
                } else {
                    if (label.isNotEmpty()) Text(label, color = CB.muted, fontSize = 12.sp, lineHeight = 16.sp)
                    Box(if (fill) Modifier.weight(1f) else Modifier, contentAlignment = if (fill && label.isNotEmpty()) Alignment.CenterEnd else Alignment.CenterStart) {
                        inner()
                    }
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = CB.muted, modifier = Modifier.size(20.dp))
            }
        }
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            containerColor = Color(0xFF202124),
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, color = if (option.enabled) CB.text else CB.muted, fontSize = 14.sp) },
                    enabled = option.enabled,
                    leadingIcon = option.color?.let { c ->
                        { Box(Modifier.size(14.dp).clip(CircleShape).background(c)) }
                    },
                    trailingIcon = if (option.selected) {
                        { SymIcon(R.drawable.sym_check, contentDescription = null, tint = CB.blue) }
                    } else null,
                    onClick = {
                        expanded = false
                        option.onClick()
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
internal fun SettingsSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides androidx.compose.ui.unit.Dp.Unspecified,
    ) {
        Layout(
            content = {
                Box(Modifier.graphicsLayer { scaleX = 0.82f; scaleY = 0.82f }) {
                    androidx.compose.material3.Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
                }
            },
        ) { measurables, constraints ->
            val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
            val w = (placeable.width * 0.82f).roundToInt()
            val h = kotlin.math.max(40.dp.roundToPx(), (placeable.height * 0.82f).roundToInt())
            layout(w, h) { placeable.place((w - placeable.width) / 2, (h - placeable.height) / 2) }
        }
    }
}

@Composable
internal fun SettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.OutlinedButton(
    onClick = onClick,
    modifier = modifier.heightIn(min = 44.dp),
    enabled = enabled,
    shape = RoundedCornerShape(10.dp),
    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
        containerColor = CB.blue.copy(alpha = if (enabled) 0.06f else 0f),
        contentColor = CB.blue,
    ),
    border = androidx.compose.foundation.BorderStroke(1.dp, CB.line),
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    content = content,
)

internal val LocalCompactSettings = androidx.compose.runtime.staticCompositionLocalOf { false }
internal val LocalCompactChip = androidx.compose.runtime.staticCompositionLocalOf { false }
