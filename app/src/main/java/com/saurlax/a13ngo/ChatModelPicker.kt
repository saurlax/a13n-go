package com.saurlax.a13ngo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun ChatModelPicker(
    models: List<ChatModel>?,
    issue: ChatIssue?,
    selectedId: String?,
    defaultModel: ChatModel?,
    onDismiss: () -> Unit,
    retry: () -> Unit,
    openSettings: () -> Unit,
    onChoose: (String?) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_choose_model)) },
        text = {
            when {
                issue != null && models == null -> ChatIssueText(issue)
                models == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp))
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (models.size > 6) OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text(stringResource(R.string.chat_search_models)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val visible = models.filter {
                        it.name.contains(query, ignoreCase = true) || it.route.contains(query, ignoreCase = true)
                    }
                    LazyColumn(Modifier.heightIn(max = 350.dp).fillMaxWidth()) {
                        item {
                            ModelChoice(
                                label = stringResource(R.string.chat_model_default),
                                description = defaultModel?.name,
                                model = defaultModel,
                                active = selectedId == null,
                            ) { onChoose(null) }
                        }
                        items(visible, key = { it.id }) { model ->
                            ModelChoice(model.name, model.route, model, selectedId == model.id) { onChoose(model.id) }
                        }
                        if (visible.isEmpty()) item {
                            Text(stringResource(R.string.chat_models_empty), Modifier.padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (issue != null && models == null) TextButton(onClick = retry) { Text(stringResource(R.string.retry)) }
            else if (models?.isEmpty() == true) TextButton(onClick = openSettings) {
                Text(stringResource(R.string.settings_models))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.inbox_close)) } },
    )
}

@Composable
private fun ModelChoice(label: String, description: String?, model: ChatModel?, active: Boolean, choose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = active, role = Role.RadioButton, onClick = choose)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatModelIcon(model?.route, model?.name.orEmpty(), 20.dp)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (!description.isNullOrBlank()) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RadioButton(selected = active, onClick = null)
    }
}
