package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nSwitch
import com.saurlax.a13ngo.ui.components.switchAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun NotificationSettings(
    enabled: Boolean, allowed: Boolean, connected: Boolean, preview: Boolean,
    categories: List<Pair<String, Boolean>>, enable: (Boolean) -> Unit,
    openSettings: () -> Unit, changePreview: (Boolean) -> Unit, changeCategory: (Int, Boolean) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.notice_session), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NoticeToggle(stringResource(Res.string.notice_enable), enabled, enable)
        if (enabled) {
            if (!allowed) {
                Text(stringResource(Res.string.notice_blocked), color = MaterialTheme.colorScheme.error)
                A13nButton(onClick = openSettings, outlined = true) { Text(stringResource(Res.string.notice_system)) }
            } else {
                Text(stringResource(if (connected) Res.string.notice_active else Res.string.notice_connecting),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            HorizontalDivider()
            NoticeToggle(stringResource(Res.string.notice_preview), preview, changePreview)
            Text(stringResource(Res.string.notice_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            categories.forEachIndexed { index, (label, checked) ->
                NoticeToggle(label, checked) { changeCategory(index, it) }
            }
        }
    }
}

@Composable
private fun NoticeToggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().switchAction(checked, change = change).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        A13nSwitch(checked, onCheckedChange = null)
    }
}
