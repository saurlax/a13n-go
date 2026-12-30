package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import com.saurlax.a13ngo.ui.HistoryThread
import com.saurlax.a13ngo.ui.WorkspaceThread
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.HistoryAction
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class HistoryTask(val row: HistoryThread, val action: HistoryAction)

@Composable
internal fun HistoryActionDialog(
    api: WorkspaceApi,
    task: HistoryTask,
    onUpdated: (WorkspaceThread) -> Unit,
    onRemoved: (List<String>) -> Unit,
    onClose: (refresh: Boolean) -> Unit,
) {
    val (row, action) = task
    val deleting = action == HistoryAction.Delete
    val renaming = action == HistoryAction.Rename
    val confirm = deleting || renaming || action == HistoryAction.Promote
    var submitting by remember { mutableStateOf(!confirm) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var preview by remember { mutableStateOf<DeletionPreview?>(null) }
    var target by remember { mutableStateOf(row) }
    var title by remember { mutableStateOf(row.thread.title.orEmpty()) }
    val trimmed = title.trim()
    val length = trimmed.codePointCount(0, trimmed.length)
    var conflict by remember { mutableStateOf(false) }

    LaunchedEffect(submitting) {
        if (!submitting) {
            if (deleting && issue == null) chatRequest({ issue = it }) {
                val current = api.deletionPreview(row.thread.id)
                if (current.version == row.metadataVersion) preview = current
                else issue = ChatIssue(Res.string.chat_delete_changed)
            }
            return@LaunchedEffect
        }
        chatRequest({
            issue = it
            if (renaming && it.status == 409) conflict = true
            submitting = false
        }) {
            when {
                deleting -> onRemoved(api.deleteThread(row.thread.id, checkNotNull(preview)))
                conflict -> {
                    target = api.latestHistoryTitle(row)
                    conflict = false
                    issue = null
                    submitting = false
                }
                else -> onUpdated(api.updateHistory(target, action, trimmed))
            }
        }
    }
    val ready = !submitting && (!deleting || preview != null) &&
        (!renaming || conflict || (length in 1..512 && trimmed != target.thread.title))
    AlertDialog(
        onDismissRequest = { if (!submitting) onClose(issue != null || target != row) },
        title = { Text(stringResource(if (deleting) Res.string.chat_delete_prompt else action.labelFor(row))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (renaming) {
                    if (target.metadataVersion != row.metadataVersion) {
                        Text(stringResource(Res.string.chat_current_title, target.thread.title ?: stringResource(Res.string.chat_new)))
                    }
                    A13nTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        enabled = !submitting,
                        isError = length > 512,
                        label = { Text(stringResource(Res.string.chat_title)) },
                    )
                } else {
                    Text(row.thread.title ?: stringResource(Res.string.chat_new), maxLines = 3)
                }
                if (action == HistoryAction.Promote) Text(stringResource(Res.string.chat_promote_warning))
                preview?.let {
                    Text(stringResource(Res.string.chat_delete_warning))
                    if (it.workers > 0) Text(stringResource(Res.string.chat_delete_workers, it.workers))
                    if (it.schedules > 0) Text(stringResource(Res.string.chat_delete_schedules, it.schedules))
                    if (it.active > 0) Text(stringResource(Res.string.chat_delete_active, it.active))
                }
                if (submitting || (deleting && preview == null && issue == null)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                issue?.let {
                    if (conflict && it.status == 409) Text(stringResource(Res.string.chat_title_conflict), color = MaterialTheme.colorScheme.error)
                    else ChatIssueText(it)
                }
            }
        },
        confirmButton = {
            if (confirm && (!deleting || issue == null)) {
                A13nTextButton(enabled = ready, onClick = { submitting = true }) {
                    val label = when {
                        conflict -> Res.string.chat_reload
                        renaming -> Res.string.chat_save
                        deleting && (preview?.active ?: 0) > 0 -> Res.string.chat_stop_delete
                        else -> action.label
                    }
                    Text(stringResource(label), color = if (deleting && ready) MaterialTheme.colorScheme.error else Color.Unspecified)
                }
            }
        },
        dismissButton = {
            if (!submitting) {
                A13nTextButton(onClick = { onClose(issue != null || target != row) }) {
                    Text(stringResource(if (confirm) Res.string.action_cancel else Res.string.action_ok))
                }
            }
        },
    )
}
