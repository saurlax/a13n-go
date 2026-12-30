package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.ChatControl
import com.saurlax.a13ngo.ui.ControlIcon
import com.saurlax.a13ngo.ui.WorkspaceThread
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.json.JSONObject

private data class NoticeItem(
    val id: String, val thread: WorkspaceThread, val title: String, val message: String,
    val kind: org.jetbrains.compose.resources.StringResource, val time: String, val unread: Boolean, val archived: Boolean,
)

private fun inboxTime(value: String): String = try {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.parse(value))
} catch (_: DateTimeParseException) {
    value
}

private class NoticeList(private val api: WorkspaceApi, private val done: Boolean) {
    var rows by mutableStateOf(emptyList<NoticeItem>())
    var cursor by mutableStateOf<String?>(null)
    var issue by mutableStateOf<ChatIssue?>(null)
    var busy by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
    var unread by mutableIntStateOf(0)
    var partial by mutableStateOf(false)

    private suspend fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        issue = null
        partial = false
        try {
            chatRequest({ issue = it }, action)
        } finally {
            busy = false
        }
    }

    suspend fun load(more: Boolean = false, pull: Boolean = false) = perform {
        refreshing = pull
        try {
            page(if (more) cursor else null)
        } finally {
            refreshing = false
        }
    }

    private suspend fun page(before: String?) {
        val query = if (done) "done" else "open"
        val suffix = before?.let { "&before=${encodePath(it)}" }.orEmpty()
        val page = api.request("/api/inbox?state=$query&limit=30$suffix")
        val items = page.getJSONArray("items")
        val batch = List(items.length()) { i ->
            val item = items.getJSONObject(i)
            NoticeItem(
                item.getString("item_id"),
                WorkspaceThread(item.getString("thread_id"), if (item.isNull("thread_title")) null else item.getString("thread_title")),
                item.getString("title"), item.getString("message"),
                when (item.getString("kind")) {
                    "needs_human" -> Res.string.notice_input
                    "milestone" -> Res.string.notice_milestone
                    else -> Res.string.notice_result
                },
                inboxTime(item.getString("created_at")), item.isNull("read_at"), item.optBoolean("thread_archived"),
            )
        }
        unread = page.getInt("unread_count")
        cursor = if (page.isNull("next_cursor")) null else page.getString("next_cursor")
        rows = if (before == null) batch else rows + batch
    }

    suspend fun update(item: NoticeItem, move: Boolean) = perform {
        if (move) {
            api.updateInbox(item.id, done = !done)
            rows = rows.filterNot { it.id == item.id }
            if (item.unread && !done) unread = (unread - 1).coerceAtLeast(0)
            if (rows.isEmpty() && cursor != null) page(cursor)
        } else {
            api.updateInbox(item.id, read = item.unread)
            rows = rows.map { if (it.id == item.id) it.copy(unread = !item.unread) else it }
            unread = (unread + if (item.unread) -1 else 1).coerceAtLeast(0)
        }
    }

    suspend fun markAll(finish: Boolean) = perform {
        val path = if (finish) "/api/inbox/mark-done" else "/api/inbox/mark-read"
        // The server commits each group separately. Reload even if only one succeeds.
        var changed = false
        for (group in listOf("needs_you", "updates")) {
            chatRequest({ issue = it }) {
                api.response(path, JSONObject().put("group", group), "POST")
                changed = true
            }
            if (issue != null) break
        }
        if (changed) {
            partial = issue != null
            page(null)
        }
    }
}

@Composable
internal fun NativeInbox(api: WorkspaceApi, onThread: (WorkspaceThread) -> Unit, showTitle: Boolean = false) {
    var done by remember(api) { mutableStateOf(false) }
    val state = remember(api, done) { NoticeList(api, done) }
    val scope = rememberCoroutineScope()
    var opened by remember(state) { mutableStateOf<String?>(null) }
    var bulk by remember(state) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(state) { state.load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (showTitle) Text(stringResource(Res.string.nav_inbox), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            val chipColors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer)
            FilterChip(!done, { done = false }, enabled = !state.busy, colors = chipColors, label = {
                Text(if (state.unread > 0) stringResource(Res.string.notice_count, state.unread) else stringResource(Res.string.inbox_open))
            })
            FilterChip(done, { done = true }, enabled = !state.busy, colors = chipColors, label = { Text(stringResource(Res.string.inbox_done)) })
        }
        if (!done && state.rows.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                A13nTextButton({ bulk = false }, Modifier.weight(1f), enabled = !state.busy && state.unread > 0) {
                    Text(stringResource(Res.string.notice_read_all))
                }
                A13nTextButton({ bulk = true }, Modifier.weight(1f), enabled = !state.busy) { Text(stringResource(Res.string.notice_done_all)) }
            }
        }
        if (state.busy && !state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.issue?.let { error ->
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (state.partial) Text(stringResource(Res.string.notice_partial))
                    ChatIssueText(error)
                }
                A13nTextButton({ scope.launch { state.load() } }, enabled = !state.busy) { Text(stringResource(Res.string.notice_reload)) }
            }
        }
        key(state) {
            RefreshPanel(state.refreshing, { scope.launch { state.load(pull = true) } }, Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.rows, key = { it.id }) { item ->
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth().rowAction(enabled = !state.busy) {
                                opened = item.id
                                if (item.unread && !done) scope.launch { state.update(item, move = false) }
                            }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                Text(stringResource(item.kind) + " · " + item.time, style = MaterialTheme.typography.labelMedium,
                                    color = if (item.unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.title, Modifier.padding(vertical = 4.dp), fontWeight = if (item.unread) FontWeight.Bold else FontWeight.Medium)
                                Text(item.message, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    if (!done) A13nTextButton({ scope.launch { state.update(item, move = false) } }, enabled = !state.busy, modifier = Modifier.weight(1f)) {
                                        Text(stringResource(if (item.unread) Res.string.notice_read else Res.string.notice_unread))
                                    }
                                    A13nTextButton({ scope.launch { state.update(item, move = true) } }, enabled = !state.busy) {
                                        Text(stringResource(if (done) Res.string.inbox_reopen else Res.string.inbox_mark_done))
                                    }
                                }
                            }
                        }
                    }
                    item {
                        if (state.cursor != null) A13nTextButton({ scope.launch { state.load(more = true) } }, enabled = !state.busy) {
                            Text(stringResource(Res.string.workspace_load_more))
                        } else if (state.rows.isEmpty() && !state.busy && state.issue == null) {
                            Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                ControlIcon(ChatControl.Inbox, MaterialTheme.colorScheme.onSurfaceVariant, 24.dp)
                                Text(stringResource(if (done) Res.string.inbox_done_empty else Res.string.inbox_empty), Modifier.padding(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    state.rows.firstOrNull { it.id == opened }?.let { item ->
        AlertDialog(onDismissRequest = { opened = null }, text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(item.kind) + " · " + item.time, color = MaterialTheme.colorScheme.primary)
                    Text(item.message)
                    item.thread.title?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                    if (item.archived) Text(stringResource(Res.string.notice_archived))
                    state.issue?.let { ChatIssueText(it) }
                }
            }
        }, dismissButton = { A13nTextButton({ opened = null }) { Text(stringResource(Res.string.inbox_close)) } },
            confirmButton = { A13nTextButton({ opened = null; onThread(item.thread) }, enabled = !state.busy) { Text(stringResource(Res.string.inbox_open_thread)) } })
    }
    bulk?.let { finish ->
        val action = stringResource(if (finish) Res.string.notice_done_all else Res.string.notice_read_all)
        AlertDialog(onDismissRequest = { bulk = null }, title = { Text(action) }, text = { Text(stringResource(Res.string.notice_bulk_scope)) },
            dismissButton = { A13nTextButton({ bulk = null }) { Text(stringResource(Res.string.inbox_close)) } },
            confirmButton = { A13nTextButton({ bulk = null; scope.launch { state.markAll(finish) } }) { Text(action) } })
    }
}
