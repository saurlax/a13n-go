package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.WorkspaceThread
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.saurlax.a13ngo.ui.resources.*
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray
import org.json.JSONObject

internal const val schedulePath = "/api/schedules"
internal val JSONObject.scheduleUrl get() = "$schedulePath/${encodePath(getString("schedule_id"))}"
internal fun JSONObject.scheduleValue(key: String) = if (isNull(key)) null else getString(key)
private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z")
internal fun scheduleTime(value: String, zone: ZoneId = ZoneId.systemDefault()): String =
    timeFormat.format(OffsetDateTime.parse(value).atZoneSameInstant(zone))

private fun schedulePages(api: WorkspaceApi, path: String) = WorkspaceItems { cursor ->
    val page = api.request("$path?limit=30" + cursor?.let { "&cursor=${encodePath(it)}" }.orEmpty())
    val rows = page.getJSONArray("items")
    WorkspacePage(List(rows.length()) { rows.getJSONObject(it) }, page.scheduleValue("next_cursor"))
}

@Composable
internal fun NativeSchedules(api: WorkspaceApi, onThread: (WorkspaceThread) -> Unit, showTitle: Boolean = false): Unit = key(api) {
    val schedules = remember { schedulePages(api, schedulePath) }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<JSONObject?>(null) }
    var editing by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(schedules) { schedules.load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (showTitle) Text(stringResource(Res.string.nav_schedules), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            A13nButton(onClick = { editing = true }, enabled = !schedules.busy) { Text(stringResource(Res.string.sch_create)) }
        }
        ScheduleList(schedules, Res.string.schedule_empty, "schedule_id") { row ->
            Surface(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().rowAction(enabled = !schedules.busy) { selected = row }
                    .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(row.getString("name"), style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(row.getString("prompt"), style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                    ScheduleSummary(row)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        A13nTextButton(onClick = { selected = row }, enabled = !schedules.busy) {
                            Text(stringResource(Res.string.sch_details))
                        }
                        Spacer(Modifier.weight(1f))
                        val status = row.getString("status")
                        if (changing == row.scheduleUrl) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else if (status != "completed") {
                            A13nTextButton(enabled = !schedules.busy, onClick = {
                                scope.launch {
                                    changing = row.scheduleUrl
                                    try {
                                        schedules.mutate {
                                            val change = JSONObject().put("expected_version", row.getLong("version"))
                                                .put("status", if (status == "enabled") "paused" else "enabled")
                                            api.request(row.scheduleUrl, change, "PATCH")
                                        }
                                    } finally { changing = null }
                                }
                            }) { Text(stringResource(if (status == "enabled") Res.string.schedule_pause else Res.string.schedule_resume)) }
                        }
                    }
                }
            }
        }
    }
    val row = selected
    if (editing) {
        ScheduleEditor(api, row, dismiss = { editing = false }, saved = {
            editing = false
            selected = null
            scope.launch { schedules.refresh() }
        })
    } else if (row != null) {
        ScheduleDetail(api, row, onThread, edit = { editing = true }, dismiss = { selected = null },
            refresh = { scope.launch { schedules.refresh() } })
    }
}

@Composable
private fun ScheduleSummary(row: JSONObject) {
    val status = row.getString("status")
    val label = when (status) {
        "enabled" -> Res.string.schedule_enabled
        "paused" -> Res.string.schedule_paused
        else -> Res.string.schedule_completed
    }
    val rule = row.getJSONObject("rule")
    val timing = when (rule.getString("kind")) {
        "once" -> scheduleTime(rule.getString("run_at"))
        "interval" -> stringResource(Res.string.sch_every, rule.getInt("interval_seconds"))
        else -> "${rule.getString("expression")} · ${rule.getString("timezone")}"
    }
    Text("${stringResource(label)} · $timing", style = MaterialTheme.typography.labelLarge,
        color = if (status == "enabled") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    if (status == "enabled" && rule.getString("kind") != "once") {
        row.scheduleValue("next_at")?.let {
            Text(stringResource(Res.string.schedule_next, scheduleTime(it)), style = MaterialTheme.typography.bodySmall)
        }
    }
    row.scheduleValue("reason")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun ScheduleList(
    state: WorkspaceItems<JSONObject>, empty: StringResource, id: String, content: @Composable (JSONObject) -> Unit,
) {
    val scope = rememberCoroutineScope()
    Column {
        state.issue?.let {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                ChatIssueText(it, Modifier.weight(1f))
                A13nTextButton(onClick = { scope.launch { state.refresh() } }) { Text(stringResource(Res.string.retry)) }
            }
        }
        RefreshPanel(state.refreshing, { scope.launch { state.pullToRefresh() } }, Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.items.distinctBy { it.getString(id) }, key = { it.getString(id) }) { content(it) }
                item {
                    when {
                        state.loading && !state.refreshing -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        state.next != null -> A13nTextButton(enabled = !state.busy, onClick = { scope.launch { state.load() } }) {
                            Text(stringResource(Res.string.workspace_load_more))
                        }
                        state.items.isEmpty() && !state.busy && state.issue == null -> Text(stringResource(empty),
                            Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScheduleDialog(dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxSize().imePadding(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.safeDrawingPadding(), content = content)
        }
    }
}

private enum class Command { Run, Delete }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDetail(
    api: WorkspaceApi, row: JSONObject, onThread: (WorkspaceThread) -> Unit, edit: () -> Unit, dismiss: () -> Unit, refresh: () -> Unit,
) {
    val history = remember { schedulePages(api, "${row.scheduleUrl}/occurrences") }
    val scope = rememberCoroutineScope()
    var command by remember { mutableStateOf<Command?>(null) }
    var busy by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var changed by remember { mutableStateOf(false) }
    val target = row.getJSONObject("target")
    val thread = target.scheduleValue("thread_id")
    val completed = row.getString("status") == "completed"
    ScheduleDialog(dismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            A13nTextButton(onClick = dismiss) { Text(stringResource(Res.string.sch_close)) }
            Spacer(Modifier.weight(1f))
            if (!completed) A13nTextButton(onClick = edit) { Text(stringResource(Res.string.sch_edit)) }
            A13nTextButton(onClick = { command = Command.Delete }) {
                Text(stringResource(Res.string.sch_delete), color = MaterialTheme.colorScheme.error)
            }
        }
        var viewingHistory by remember { mutableStateOf(false) }
        SecondaryTabRow(selectedTabIndex = if (viewingHistory) 1 else 0) {
            Tab(!viewingHistory, { viewingHistory = false }, text = { Text(stringResource(Res.string.sch_details)) })
            Tab(viewingHistory, { viewingHistory = true }, text = { Text(stringResource(Res.string.sch_history)) })
        }
        if (viewingHistory) {
            LaunchedEffect(history) { history.refresh() }
            ScheduleList(history, Res.string.sch_no_runs, "occurrence_id") { run ->
                ScheduleRun(api, run) { id -> dismiss(); onThread(WorkspaceThread(id, null)) }
            }
        } else {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(row.getString("name"), style = MaterialTheme.typography.titleLarge)
                ScheduleSummary(row)
                Text(stringResource(Res.string.sch_count, row.getLong("run_count"), row.scheduleValue("max_runs") ?: "∞"))
                row.scheduleValue("expires_at")?.let { Text(stringResource(Res.string.sch_expiry, scheduleTime(it))) }
                Text(stringResource(Res.string.sch_late_value, row.getInt("max_lateness_seconds")))
                HorizontalDivider()
                if (thread != null) {
                    val title = row.scheduleValue("thread_title")
                    A13nTextButton(onClick = { dismiss(); onThread(WorkspaceThread(thread, title)) }) {
                        Text(stringResource(Res.string.sch_target_chat, title ?: thread))
                    }
                } else {
                    Text(stringResource(Res.string.sch_new_chat), style = MaterialTheme.typography.titleMedium)
                    for ((key, label) in targetFields) {
                        target.scheduleValue(key)?.let { Text("${stringResource(label)} · $it") }
                    }
                }
                if (!completed) A13nButton(onClick = { command = Command.Run }) { Text(stringResource(Res.string.sch_run)) }
                Text(stringResource(Res.string.sch_prompt), style = MaterialTheme.typography.titleMedium)
                Text(row.getString("prompt"))
            }
        }
        command?.let { action ->
            val delete = action == Command.Delete
            var stop by remember { mutableStateOf(false) }
            val cancel = { if (!busy) { command = null; issue = null; if (changed) dismiss() } }
            AlertDialog(onDismissRequest = cancel,
                title = { Text(stringResource(if (delete) Res.string.sch_delete_title else Res.string.sch_run_title, row.getString("name")),
                    maxLines = 3, overflow = TextOverflow.Ellipsis) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (delete) {
                            Text(stringResource(if (thread == null) Res.string.sch_delete_new else Res.string.sch_delete_existing))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = stop, onCheckedChange = { stop = it }, enabled = !busy)
                                Text(stringResource(Res.string.sch_stop))
                            }
                        } else Text(row.getString("prompt"))
                        issue?.let { ChatIssueText(it) }
                        if (changed) Text(stringResource(Res.string.sch_changed), color = MaterialTheme.colorScheme.error)
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                },
                dismissButton = { A13nTextButton(onClick = cancel, enabled = !busy) { Text(stringResource(Res.string.sch_cancel)) } },
                confirmButton = {
                    A13nTextButton(enabled = !busy && !changed, onClick = {
                        if (!busy) {
                            busy = true
                            issue = null
                            scope.launch {
                                try {
                                    chatRequest({ issue = it }) {
                                        // Neither command takes expected_version. Recheck before acting on a stale list.
                                        if (api.request(row.scheduleUrl).getLong("version") != row.getLong("version")) {
                                            changed = true
                                        } else if (delete) {
                                            api.response("${row.scheduleUrl}?stop_active=$stop", null, "DELETE")
                                            dismiss()
                                        } else {
                                            api.request("${row.scheduleUrl}/run-now", JSONObject())
                                            command = null
                                            viewingHistory = true
                                        }
                                        refresh()
                                    }
                                } finally { busy = false }
                            }
                        }
                    }) { Text(stringResource(if (delete) Res.string.sch_delete else Res.string.sch_run),
                        color = if (delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                })
        }
    }
}

@Composable
private fun ScheduleRun(api: WorkspaceApi, run: JSONObject, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var unread by rememberSaveable(run.getLong("revision"), run.getLong("read_revision")) {
        mutableStateOf(run.getLong("read_revision") < run.getLong("revision"))
    }
    var busy by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    val status = when (run.getString("status")) {
        "dispatching" -> Res.string.sch_dispatching
        "running" -> Res.string.sch_running
        "suspended" -> Res.string.sch_suspended
        "succeeded" -> Res.string.sch_succeeded
        "quiet" -> Res.string.sch_quiet
        "failed" -> Res.string.sch_failed
        "cancelled" -> Res.string.sch_cancelled
        else -> Res.string.sch_skipped
    }
    val trigger = if (run.getString("trigger") == "manual") Res.string.sch_manual else Res.string.sch_timer
    Surface(shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${stringResource(status)} · ${stringResource(trigger)}", style = MaterialTheme.typography.titleMedium)
            Text(scheduleTime(run.getString("due_at")))
            run.scheduleValue("finished_at")?.let { Text(stringResource(Res.string.sch_finished, scheduleTime(it)),
                style = MaterialTheme.typography.bodySmall) }
            run.scheduleValue("reason")?.let { Text(it) }
            (run.scheduleValue("error_message") ?: run.scheduleValue("error_code"))?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            run.scheduleValue("thread_id")?.let { id ->
                A13nTextButton(onClick = { open(id) }) { Text(stringResource(Res.string.sch_open)) }
            }
            issue?.let { ChatIssueText(it) }
            if (unread) A13nTextButton(enabled = !busy, onClick = {
                if (!busy) {
                    busy = true
                    issue = null
                    scope.launch {
                        try {
                            chatRequest({ issue = it }) {
                                val receipt = JSONObject().put("occurrence_id", run.getString("occurrence_id"))
                                    .put("revision", run.getLong("revision"))
                                api.response("$schedulePath/mark-read", JSONObject().put("occurrences", JSONArray().put(receipt)), "POST")
                                unread = false
                            }
                        } finally { busy = false }
                    }
                }
            }) { Text(stringResource(Res.string.sch_read)) }
        }
    }
}
