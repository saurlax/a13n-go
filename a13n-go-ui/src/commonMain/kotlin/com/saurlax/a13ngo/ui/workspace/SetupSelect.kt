package com.saurlax.a13ngo.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.LocalDesktopUi
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun <T> SetupSelect(label: String, items: List<T>, current: T, enabled: Boolean, name: (T) -> String, select: (T) -> Unit) {
    if (LocalDesktopUi.current) {
        SettingsSelect(label, name(current), items.map(name), enabled) { select(items[it]) }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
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
        confirmButton = { TextButton(onClick = { expanded = false }) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
