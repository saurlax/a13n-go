package com.saurlax.a13ngo.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.ChatControl
import com.saurlax.a13ngo.ui.ControlIcon
import com.saurlax.a13ngo.ui.LocalDesktopUi
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun A13nSelect(
    label: String?, value: String, options: List<String>, enabled: Boolean, select: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val separateLabel = label != null && LocalDesktopUi.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(A13nTheme.itemSpacing)) {
        if (label != null && separateLabel) Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Box(if (separateLabel) Modifier.weight(1.5f).wrapContentWidth(Alignment.End) else Modifier.fillMaxWidth()) {
            A13nButton({ expanded = true }, enabled = enabled && options.isNotEmpty(), outlined = true) {
                if (!separateLabel && label != null) Text(label, Modifier.weight(1f))
                Text(value, Modifier.weight(1f, fill = !separateLabel && label == null),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(A13nTheme.itemSpacing))
                ControlIcon(ChatControl.Down, size = A13nTheme.chevronSize)
            }
            A13nDropdownMenu(expanded, { expanded = false }) {
                options.forEachIndexed { index, option ->
                    A13nDropdownMenuItem(text = { Text(option) }, onClick = { expanded = false; select(index) })
                }
            }
        }
    }
}

@Composable
internal fun <T> A13nSelect(label: String, items: List<T>, current: T, enabled: Boolean, name: (T) -> String, select: (T) -> Unit) {
    if (LocalDesktopUi.current) {
        A13nSelect(label, name(current), items.map(name), enabled) { select(items[it]) }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { expanded = true }, enabled = enabled && items.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(name(current), style = MaterialTheme.typography.bodyLarge)
            }
            Text("▾")
        }
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false }, title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEach { option ->
                    Surface(onClick = { expanded = false; select(option) }, shape = RoundedCornerShape(12.dp),
                        color = if (current == option) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = current == option, onClick = null)
                            Text(name(option), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { A13nTextButton(onClick = { expanded = false }) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
