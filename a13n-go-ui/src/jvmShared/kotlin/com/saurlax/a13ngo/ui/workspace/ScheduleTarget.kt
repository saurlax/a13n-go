package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nButton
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
import org.json.JSONObject

internal val targetFields = mapOf("project_id" to Res.string.sch_project, "agent_id" to Res.string.sch_agent, "model_id" to Res.string.sch_model)
private data class Choice(val id: String, val title: String, val external: Boolean = false)

private fun JSONArray.choices(field: String) = List(length()) { i ->
    val item = getJSONObject(i)
    Choice(item.getString(field), item.getString("name"), item.optString("kind") == "acp_agent")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleTarget(api: WorkspaceApi, row: JSONObject?, target: JSONObject, enabled: Boolean, update: (JSONObject) -> Unit) {
    val existing = target.getString("mode") == "thread"
    var selected by remember { mutableStateOf(row?.scheduleValue("thread_title")) }
    var field by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<Map<String, List<Choice>>>(emptyMap()) }
    var attempt by remember { mutableIntStateOf(0) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    LaunchedEffect(existing, attempt) {
        if (!existing && choices.isEmpty()) {
            issue = null
            chatRequest({ issue = it }) {
                val catalog = api.request("/api/selectors")
                val projects = JSONArray(api.response("/api/projects", null, "GET"))
                choices = mapOf(
                    "agent_id" to catalog.getJSONArray("agents").choices("agent_id"),
                    "model_id" to catalog.getJSONArray("models").choices("model_id"),
                    "project_id" to projects.choices("project_id"),
                )
            }
        }
    }
    Text(stringResource(Res.string.sch_target), style = MaterialTheme.typography.titleMedium)
    if (row == null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!existing, { if (existing) update(JSONObject().put("mode", "new_thread")) },
                { Text(stringResource(Res.string.sch_new_chat)) }, enabled = enabled)
            FilterChip(existing, {
                if (!existing) { selected = null; update(JSONObject().put("mode", "thread")) }
            }, { Text(stringResource(Res.string.sch_existing)) }, enabled = enabled)
        }
    } else Text(stringResource(if (existing) Res.string.sch_existing else Res.string.sch_new_chat))
    if (existing) {
        A13nButton(onClick = { field = "thread_id" }, enabled = enabled, modifier = Modifier.fillMaxWidth(), outlined = true) {
            Text(selected ?: target.scheduleValue("thread_id") ?: stringResource(Res.string.sch_select),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    } else {
        issue?.let {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChatIssueText(it, Modifier.weight(1f))
                A13nTextButton(onClick = { attempt++ }) { Text(stringResource(Res.string.retry)) }
            }
        }
        if (choices.isEmpty() && issue == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        val external = choices["agent_id"]?.any { it.external && it.id == target.scheduleValue("agent_id") } == true
        targetFields.forEach { (key, label) ->
            if (key != "model_id" || !external) {
                val id = target.scheduleValue(key)
                val omitted = if (key == "project_id") Res.string.chat_history_no_project else Res.string.sch_default
                val title = choices[key]?.firstOrNull { it.id == id }?.title ?: id ?: stringResource(omitted)
                A13nButton(onClick = { field = key }, modifier = Modifier.fillMaxWidth(),
                    enabled = enabled && key in choices, outlined = true) {
                    Text(stringResource(label))
                    Spacer(Modifier.width(10.dp))
                    Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    field?.let { key ->
        SchedulePicker(api, key, choices[key].orEmpty(), dismiss = { field = null }) { choice ->
            val next = JSONObject(target.toString()).put(key, choice?.id)
            if (key == "thread_id") selected = choice?.title
            if (key == "agent_id" && choice?.id != target.scheduleValue(key)) next.remove("model_id")
            update(next)
            field = null
        }
    }
}

private suspend fun WorkspaceApi.scheduleThreads(cursor: String?, query: String): WorkspacePage<Choice> {
    val page = request(buildString {
        append("/api/threads?limit=30")
        if (cursor != null) append("&cursor=${encodePath(cursor)}")
        if (query.isNotEmpty()) append("&query=${encodePath(query)}")
    })
    val threads = page.getJSONArray("threads")
    val rows = buildList {
        for (i in 0 until threads.length()) {
            val chat = threads.getJSONObject(i)
            if (!chat.isNull("parent_thread_id") || !chat.isNull("coordinator_thread_id") || !chat.isNull("memory_scope") ||
                !chat.isNull("schedule_id") || !chat.isNull("app_id") || chat.optBoolean("hidden") || chat.optBoolean("archived")) continue
            when (chat.getJSONObject("configuration").getJSONObject("agent_source").getString("kind")) {
                "app", "live", "memory" -> continue
            }
            val id = chat.getString("thread_id")
            if (id != "thread_bot") add(Choice(id, chat.scheduleValue("title")
                ?: chat.optJSONObject("excerpt")?.scheduleValue("first_input") ?: id))
        }
    }
    return WorkspacePage(rows, page.scheduleValue("next_cursor"))
}

@Composable
private fun SchedulePicker(api: WorkspaceApi, field: String, options: List<Choice>, dismiss: () -> Unit, choose: (Choice?) -> Unit) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    val query = input.trim()
    val chat = field == "thread_id"
    val page = remember(query) { WorkspaceItems { cursor -> api.scheduleThreads(cursor, query) } }
    if (chat) LaunchedEffect(page) {
        if (query.isNotEmpty()) delay(260)
        page.load()
    }
    val rows = if (chat) page.items.distinctBy { it.id } else options.filter {
        it.title.contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true)
    }
    ScheduleDialog(dismiss) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(targetFields[field] ?: Res.string.sch_select), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            A13nTextButton(onClick = dismiss) { Text(stringResource(Res.string.sch_cancel)) }
        }
        A13nTextField(input, { if (it.length <= 500) input = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true, label = { Text(stringResource(Res.string.sch_search)) })
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            if (query.isEmpty()) item {
                A13nTextButton(onClick = { choose(if (chat) Choice("thread_bot", "Bot") else null) }) {
                    Text(if (chat) "Bot" else stringResource(if (field == "project_id") Res.string.chat_history_no_project else Res.string.sch_default))
                }
            }
            items(rows, key = { it.id }) { choice ->
                Column(Modifier.fillMaxWidth().rowAction { choose(choice) }.padding(vertical = 12.dp, horizontal = 8.dp)) {
                    Text(choice.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (choice.title != choice.id) Text(choice.id, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
            item {
                val issue = page.issue
                when {
                    chat && page.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    chat && issue != null -> {
                        ChatIssueText(issue)
                        A13nTextButton(onClick = { scope.launch { page.load() } }) { Text(stringResource(Res.string.retry)) }
                    }
                    chat && page.next != null -> A13nTextButton(onClick = { scope.launch { page.load() } }) {
                        Text(stringResource(Res.string.workspace_load_more))
                    }
                    rows.isEmpty() -> Text(stringResource(Res.string.search_empty))
                }
            }
        }
    }
}
