package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray

internal data class ShareOption(val id: String, val label: String)

private suspend fun WorkspaceApi.shareTargets(threads: Boolean, query: String, cursor: String?): WorkspacePage<ShareOption> {
    if (!threads) {
        val projects = JSONArray(response("/api/projects", null, "GET"))
        return WorkspacePage(List(projects.length()) {
            val project = projects.getJSONObject(it)
            ShareOption(project.getString("project_id"), project.getString("name"))
        }, null)
    }
    val path = buildString {
        append("/api/threads?limit=50&include_archived=true")
        if (query.isNotEmpty()) append("&query=${encodePath(query)}")
        if (cursor != null) append("&cursor=${encodePath(cursor)}")
    }
    val page = request(path)
    val rows = page.getJSONArray("threads")
    val options = buildList {
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (!row.isNull("parent_thread_id") || !row.isNull("app_id") || !row.isNull("schedule_id") ||
                !row.isNull("memory_scope")) continue
            when (row.getJSONObject("configuration").optJSONObject("agent_source")?.optString("kind")) {
                "live", "bot", "computer" -> continue
            }
            val chat = row.thread()
            add(ShareOption(chat.id, chat.title ?: chat.id))
        }
    }
    return WorkspacePage(options, page.opt("next_cursor") as? String)
}

@Composable
internal fun ShareOptionDialog(
    title: String,
    onDismiss: () -> Unit,
    onSelect: (ShareOption) -> Unit,
    api: WorkspaceApi? = null,
    threads: Boolean = false,
    options: List<ShareOption> = emptyList(),
    extraActions: @Composable ColumnScope.() -> Unit = {},
) {
    var search by remember { mutableStateOf("") }
    val remoteQuery = if (threads) search.trim() else ""
    val state = remember(api, remoteQuery, threads) {
        api?.let { WorkspaceItems { cursor -> it.shareTargets(threads, remoteQuery, cursor) } }
    }
    LaunchedEffect(state) {
        if (remoteQuery.isNotEmpty()) delay(260)
        state?.load()
    }
    val scope = rememberCoroutineScope()
    val all = state?.items ?: options
    val rows = remember(all, search) {
        val query = search.trim()
        if (threads || query.isEmpty()) all else all.filter { it.label.contains(query, true) || it.id.contains(query, true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                A13nTextField(search, { search = it.take(500) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(Res.string.nav_search)) })
                key(search) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                        item { Column(Modifier.fillMaxWidth(), content = extraActions) }
                        items(rows) { row ->
                            Column(Modifier.fillMaxWidth().rowAction { onSelect(row) }.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(row.label, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                                if (row.label != row.id) Text(row.id, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            }
                        }
                        item {
                            when {
                                state?.busy == true -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                state?.issue != null -> ShareReadIssue(state.issue!!) { scope.launch { state.load() } }
                                state?.next != null -> A13nTextButton(onClick = { scope.launch { state.load() } }) {
                                    Text(stringResource(Res.string.workspace_load_more))
                                }
                                rows.isEmpty() -> Text(stringResource(Res.string.share_no_results), Modifier.padding(vertical = 16.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { A13nTextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
internal fun ShareReadIssue(issue: ChatIssue, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ChatIssueText(issue, Modifier.weight(1f))
        A13nTextButton(onClick = retry) { Text(stringResource(Res.string.retry)) }
    }
}
