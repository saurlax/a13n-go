package com.saurlax.a13ngo.ui.workspace

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.ChatControl
import com.saurlax.a13ngo.ui.ControlIcon
import com.saurlax.a13ngo.ui.LocalDesktopUi
import com.saurlax.a13ngo.ui.WorkspaceDropdown
import com.saurlax.a13ngo.ui.WorkspaceMenuItem

@Composable
internal fun SettingsInput(
    value: String, update: (String) -> Unit, label: String, modifier: Modifier, enabled: Boolean = true,
) {
    if (!LocalDesktopUi.current) {
        OutlinedTextField(value, update, modifier, enabled = enabled, singleLine = true, label = { Text(label) })
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value, update, modifier.heightIn(min = 32.dp).semantics { contentDescription = label }
            .border(1.dp, if (focused) colors.primary else colors.outlineVariant, RoundedCornerShape(8.dp)),
        enabled = enabled, singleLine = true, interactionSource = interaction,
        cursorBrush = SolidColor(colors.primary), textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
    ) { field ->
        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            field()
        }
    }
}

@Composable
internal fun SettingsButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, outlined: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val desktop = LocalDesktopUi.current
    val size = if (desktop) modifier.heightIn(min = 32.dp) else modifier
    val shape = if (desktop) RoundedCornerShape(8.dp) else ButtonDefaults.shape
    val padding = if (desktop) PaddingValues(horizontal = 12.dp, vertical = 6.dp) else ButtonDefaults.ContentPadding
    if (outlined) OutlinedButton(onClick, size, enabled, shape, contentPadding = padding, content = content)
    else Button(onClick, size, enabled, shape, contentPadding = padding, content = content)
}

@Composable
internal fun SettingsSelect(
    label: String?, value: String, options: List<String>, enabled: Boolean, select: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val separateLabel = label != null && LocalDesktopUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null && separateLabel) Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Box(if (separateLabel) Modifier.weight(1.5f).wrapContentWidth(Alignment.End) else Modifier.fillMaxWidth()) {
            SettingsButton({ expanded = true }, enabled = enabled && options.isNotEmpty(), outlined = true) {
                if (!separateLabel && label != null) Text(label, Modifier.weight(1f))
                Text(value, Modifier.weight(1f, fill = !separateLabel && label == null),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                ControlIcon(ChatControl.Down)
            }
            WorkspaceDropdown(expanded, { expanded = false }) {
                options.forEachIndexed { index, option ->
                    WorkspaceMenuItem(text = { Text(option) }, onClick = { expanded = false; select(index) })
                }
            }
        }
    }
}
