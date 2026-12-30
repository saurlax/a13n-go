package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nSwitch
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import com.saurlax.a13ngo.ui.components.switchAction
import com.saurlax.a13ngo.ui.WorkspaceThread
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.value(name: String): String? = if (isNull(name)) null else optString(name)
private fun JSONArray.rows() = List(length()) { getJSONObject(it) }

private data class Catalog(val selectors: JSONObject, val projects: JSONArray, val detail: JSONObject?)
private data class Option(val id: Any?, val name: String, val note: String? = null) {
    // JSONObject.NULL.equals(null) is true, but an omitted project inherits the global default.
    fun matches(selected: Any?) = if (selected === null) id === null else id == selected
}
private data class Confirmation(val title: StringResource, val text: String, val accept: () -> Unit)

private val resourceGroups = listOf(
    Triple("harness_plugins", "harness_plugin_ids", Res.string.thopt_plugins),
    Triple("environment_run_extensions", "environment_run_extension_ids", Res.string.thopt_extensions),
    Triple("mcp_servers", "mcp_server_ids", Res.string.thopt_servers),
)

@Composable
private fun Resources(selectors: JSONObject, config: JSONObject, patch: JSONObject, enabled: Boolean,
                      creating: Boolean, change: (String, Any?) -> Unit) {
    val roots = patch.optJSONArray("local_roots") ?: config.optJSONArray("local_roots")
    val directories = config.optJSONArray("environment_bindings")?.rows().orEmpty()
    var editing by remember { mutableStateOf(false) }
    Section(Res.string.thopt_working)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column {
            Field(Res.string.thopt_roots, roots?.strings()?.joinToString("\n")?.ifEmpty { null } ?: stringResource(Res.string.thopt_none), enabled) { editing = true }
            if (editing) {
                var text by remember { mutableStateOf(roots?.strings()?.joinToString("\n").orEmpty()) }
                val entries = text.lines().filterNot { it.isBlank() }
                AlertDialog(onDismissRequest = { editing = false }, title = { Text(stringResource(Res.string.thopt_roots)) }, text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Caption(stringResource(Res.string.thopt_roots_hint))
                        A13nTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 8,
                            isError = entries.size > 64 || entries.size != entries.distinct().size)
                    }
                }, confirmButton = {
                    A13nTextButton(enabled = entries.size <= 64 && entries.size == entries.distinct().size, onClick = {
                        change("local_roots", JSONArray(entries)); editing = false
                    }) { Text(stringResource(Res.string.chat_save)) }
                }, dismissButton = { A13nTextButton(onClick = { editing = false }) { Text(stringResource(Res.string.action_cancel)) } })
            }
            directories.forEach {
                Box(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp)) {
                    Caption("${it.optString("alias")} · ${it.optString("device_id")}\n${it.optString("working_directory")}")
                }
            }
            for ((group, field, label) in resourceGroups) key(field) {
                val selected = (patch.optJSONArray(field) ?: config.optJSONArray(field))?.strings().orEmpty()
                val choices = selectors.optJSONArray(group)?.rows().orEmpty().associate { it.optString("resource_id") to it.optString("name") }
                if (choices.isNotEmpty() || selected.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                    var expanded by remember { mutableStateOf(false) }
                    val names = selected.joinToString { choices[it] ?: it }
                    Field(label, names.ifEmpty { stringResource(Res.string.thopt_none) }, enabled) { expanded = true }
                    if (expanded) {
                        var ids by remember { mutableStateOf(selected) }
                        val all = choices.keys + selected
                        AlertDialog(onDismissRequest = { expanded = false }, title = { Text(stringResource(label)) }, text = {
                            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                                items(all.toList()) { id ->
                                    Row(Modifier.fillMaxWidth().toggleable(id in ids, role = Role.Checkbox) {
                                        ids = if (it) ids + id else ids - id
                                    }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(choices[id] ?: id, Modifier.weight(1f))
                                        Checkbox(id in ids, onCheckedChange = null)
                                    }
                                }
                            }
                        }, confirmButton = {
                            A13nTextButton(onClick = { change(field, JSONArray(ids)); expanded = false }) { Text(stringResource(Res.string.chat_save)) }
                        }, dismissButton = {
                            if (creating) A13nTextButton(onClick = { change(field, null); expanded = false }) { Text(stringResource(Res.string.thopt_default)) }
                            else A13nTextButton(onClick = { expanded = false }) { Text(stringResource(Res.string.action_cancel)) }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteData(api: WorkspaceApi, path: String, body: JSONObject? = null, content: @Composable (JSONObject) -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    key(api, path, body, retry) {
        var data by remember { mutableStateOf<JSONObject?>(null) }
        var issue by remember { mutableStateOf<ChatIssue?>(null) }
        LaunchedEffect(Unit) { chatRequest({ issue = it }) { data = api.request(path, body) } }
        val loaded = data
        if (loaded != null) content(loaded)
        else issue?.let { RetryIssue(it) { retry++ } } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun Skills(api: WorkspaceApi, path: String, body: JSONObject?) {
    var open by remember { mutableStateOf(false) }
    A13nTextButton(onClick = { open = true }) { Text(stringResource(Res.string.thopt_skills)) }
    if (!open) return
    AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(Res.string.thopt_skills)) }, text = {
        RemoteData(api, path, body) { response ->
            var query by remember { mutableStateOf("") }
            val skills = remember(response) { response.optJSONArray("items")?.rows().orEmpty() }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (skills.size > 6) Search(query) { query = it }
                val matches = skills.filter { it.optString("name").contains(query, true) || it.optString("description").contains(query, true) }
                if (matches.isEmpty()) Caption(stringResource(Res.string.thopt_none))
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(matches) { item ->
                        Text(item.optString("name"), style = MaterialTheme.typography.titleSmall)
                        Text(item.optString("description"), style = MaterialTheme.typography.bodyMedium)
                        Caption("${item.optString("source_id")} · ${item.optString("logical_path")}")
                        HorizontalDivider(Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }, confirmButton = { A13nTextButton(onClick = { open = false }) { Text(stringResource(Res.string.inbox_close)) } })
}

@Composable
private fun Workers(api: WorkspaceApi, id: String, enabled: Boolean, open: (WorkspaceThread) -> Unit) {
    var cursor by remember { mutableStateOf<String?>(null) }
    val url = "/api/threads/activity?coordinator_thread_id=${encodePath(id)}&limit=20" + cursor?.let { "&cursor=${encodePath(it)}" }.orEmpty()
    Section(Res.string.thopt_workers)
    RemoteData(api, url) { page ->
        val workers = page.optJSONArray("rows")?.rows().orEmpty()
        if (workers.isEmpty()) Caption(stringResource(Res.string.thopt_none))
        for (row in workers) {
            val summary = row.optJSONObject("thread") ?: continue
            val worker = summary.thread()
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().rowAction(enabled = enabled) { open(worker) }.padding(12.dp)) {
                    Text(worker.title ?: worker.id, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Caption("${row.optString("agent_name")} · ${row.optString("environment_name")}")
                }
            }
        }
        Row {
            if (cursor != null) A13nTextButton(onClick = { cursor = null }) { Text(stringResource(Res.string.thopt_first)) }
            page.value("next_cursor")?.let { next -> A13nTextButton(onClick = { cursor = next }) { Text(stringResource(Res.string.thopt_next)) } }
        }
    }
}

@Composable
private fun Usage(api: WorkspaceApi, path: String) {
    RemoteData(api, "$path/context-usage") { data ->
        val used = data.value("latest_request_tokens")?.toLongOrNull()
        val limit = data.value("context_window")?.toLongOrNull()
        if (used != null) {
            Text(stringResource(Res.string.thopt_context, used, limit?.toString() ?: "—"))
            if (limit != null && limit > 0) LinearProgressIndicator(progress = { (used.toFloat() / limit).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        } else Caption(stringResource(Res.string.thopt_no_context))
        data.value("model_id")?.let { Caption(it) }
        data.optJSONObject("peer_reported_session_cost")?.let { Caption(stringResource(Res.string.thopt_peer, it.optString("amount"), it.optString("currency"))) }
    }
    RemoteData(api, "$path/usage") { UsageTotals(it) }
}

internal fun JSONObject.tokenCounts(): Map<String, Long> {
    val tokens = optJSONArray("tokens")
    return if (tokens == null) emptyMap() else (0 until tokens.length()).associate { i ->
        val pair = tokens.getJSONArray(i)
        pair.getString(0) to pair.getLong(1)
    }
}

@Composable
internal fun UsageTotals(data: JSONObject) {
    data.optJSONObject("combined")?.let { totals ->
        val counts = totals.tokenCounts()
        Text(stringResource(Res.string.thopt_requests, totals.optLong("model_requests"), counts["input_tokens"] ?: 0L, counts["output_tokens"] ?: 0L))
        val unknown = totals.optLong("unknown_model_costs")
        Caption(stringResource(if (unknown == 0L) Res.string.thopt_cost else Res.string.thopt_partial_cost, totals.optString("model_cost_usd")))
        val cacheRead = if (totals.optLong("unknown_cache_reads") == 0L) (counts["cache_read_tokens"] ?: 0L).toString() else "—"
        val cacheWrite = if (totals.optLong("unknown_cache_writes") == 0L) (counts["cache_write_tokens"] ?: 0L).toString() else "—"
        Caption(stringResource(Res.string.thopt_cache, cacheRead, cacheWrite))
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Section(label: StringResource) {
    Text(stringResource(label), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun RetryIssue(issue: ChatIssue, retry: () -> Unit) {
    Column {
        ChatIssueText(issue)
        A13nTextButton(onClick = retry) { Text(stringResource(Res.string.retry)) }
    }
}

@Composable
private fun Toggle(label: StringResource, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().switchAction(checked, enabled, change).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f))
        A13nSwitch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Field(label: StringResource, value: String, enabled: Boolean, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowAction(enabled = enabled, onClick = open).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Caption(stringResource(label))
            Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (enabled) Text("›", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Picker(label: StringResource, options: List<Option>, selected: Any?, enabled: Boolean, change: (Any?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val chosen = options.firstOrNull { it.matches(selected) }
    Field(label, chosen?.name ?: selected?.toString() ?: stringResource(Res.string.thopt_default), enabled && options.isNotEmpty()) { open = true }
    if (!open) return
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(label)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (options.size > 6) Search(query) { query = it }
            val visible = options.filter { it.name.contains(query, true) || it.note?.contains(query, true) == true }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                if (visible.isEmpty()) item { Caption(stringResource(Res.string.thopt_none)) }
                items(visible) { option ->
                    val active = option.matches(selected)
                    Row(Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) {
                        open = false
                        if (!active) change(option.id)
                    }.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(option.name, style = MaterialTheme.typography.bodyLarge)
                            option.note?.takeIf { it.isNotBlank() }?.let { Caption(it) }
                        }
                        RadioButton(active, onClick = null)
                    }
                }
            }
        }
    }, confirmButton = { A13nTextButton(onClick = { open = false }) { Text(stringResource(Res.string.inbox_close)) } })
}

@Composable
private fun Search(query: String, change: (String) -> Unit) {
    A13nTextField(query, change, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(Res.string.thopt_search)) })
}

@Composable
private fun SelectionFields(
    catalog: Catalog, config: JSONObject?, patch: JSONObject, agent: JSONObject?, agentId: String?, project: String?,
    environment: String?, enabled: Boolean, projectEnabled: Boolean, change: (String, Any?) -> Unit,
) {
    val creating = catalog.detail == null
    val default = stringResource(Res.string.thopt_default)
    val noProject = stringResource(Res.string.thopt_no_project)
    val selectors = catalog.selectors
    val models = selectors.optJSONArray("models")?.rows().orEmpty()
    val environments = selectors.optJSONArray("environments")?.rows().orEmpty()
    val profile = environments.find { it.value("profile_id") == environment }
    val projects = catalog.projects.rows()
    val projectName = projects.find { it.value("project_id") == project }?.value("name") ?: project ?: noProject
    val external = agent?.value("kind") == "acp_agent"
    val override = if (patch.has("default_model_id")) patch.value("default_model_id") else config?.value("default_model_id")
    val model = models.find { it.value("model_id") == (override ?: agent?.value("model_id")) }
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column {
            if (projectEnabled) {
                val choices = buildList {
                    if (creating) add(Option(null, if (patch.has("project_id")) default else "$default · $projectName"))
                    add(Option(JSONObject.NULL, noProject))
                    projects.forEach { add(Option(it.value("project_id"), it.optString("name"), it.optJSONArray("roots")?.strings()?.joinToString("\n"))) }
                }
                Picker(Res.string.thopt_project, choices, if (creating) patch.opt("project_id") else project ?: JSONObject.NULL, enabled) { change("project_id", it) }
            } else Field(Res.string.thopt_project, projectName, false) {}
            HorizontalDivider(Modifier.padding(horizontal = 14.dp))
            val agents = buildList {
                if (creating) add(Option(null, if (patch.has("agent_id") || agent == null) default else "$default · ${agent.optString("name")}"))
                selectors.optJSONArray("agents")?.rows()?.forEach {
                    val suffix = if (it.value("kind") == "acp_agent") " · ACP" else ""
                    add(Option(it.value("agent_id"), it.optString("name") + suffix, it.value("description")))
                }
            }
            Picker(Res.string.thopt_agent, agents, if (creating) patch.value("agent_id") else agentId, enabled) { change("agent_id", it) }
            if (!external || override != null) {
                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                val modelDefault = stringResource(Res.string.chat_model_default)
                val modelName = models.find { it.value("model_id") == agent?.value("model_id") }?.value("name")
                val choices = buildList {
                    add(Option(null, if (modelName == null) modelDefault else "$modelDefault · $modelName"))
                    models.forEach { add(Option(it.value("model_id"), it.optString("name"), it.value("route"))) }
                }
                Picker(Res.string.thopt_model, choices, override, enabled) { change("default_model_id", it ?: if (creating) null else JSONObject.NULL) }
                if (model != null && !external) ModelControls(model, config, patch, enabled, change)
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp))
            val profiles = buildList {
                if (creating) add(Option(null, if (patch.has("environment_profile_id") || profile == null) default else "$default · ${profile.optString("name")}"))
                environments.forEach { add(Option(it.value("profile_id"), it.optString("name"), it.value("description"))) }
            }
            Picker(Res.string.thopt_environment, profiles, if (creating) patch.value("environment_profile_id") else environment, enabled) { change("environment_profile_id", it) }
            profile?.value("description")?.let { Box(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) { Caption(it) } }
        }
    }
}

@Composable
private fun ModelControls(model: JSONObject, config: JSONObject?, patch: JSONObject, enabled: Boolean, change: (String, Any?) -> Unit) {
    val controls = patch.optJSONObject("model_controls") ?: if (patch.has("agent_id") || patch.has("default_model_id")) null else config?.optJSONObject("model_controls")
    val default = Option(null, stringResource(Res.string.thopt_default))
    fun update(name: String, value: Any?) {
        val next = if (controls == null) JSONObject() else JSONObject(controls.toString())
        next.put(name, value)
        change("model_controls", next)
    }
    val thinking = model.optJSONObject("thinking")
    if (thinking?.value("status") == "supported") {
        val choices = buildList {
            add(default)
            thinking.optJSONArray("options")?.rows()?.filter { !it.isNull("value") && it.isNull("disabled_reason") }?.forEach {
                add(Option(it.opt("value"), it.optString("label"), it.value("description")))
            }
        }
        Picker(Res.string.thopt_thinking, choices, controls?.opt("thinking")?.takeUnless { it === JSONObject.NULL }, enabled) { update("thinking", it) }
    }
    val fast = model.optJSONObject("fast")
    if (fast?.optBoolean("supported") == true) {
        val on = stringResource(Res.string.thopt_on)
        val off = stringResource(Res.string.thopt_off)
        val ultra = stringResource(Res.string.thopt_ultra)
        val choices = buildList {
            add(default); add(Option(true, on)); add(Option(false, off))
            if (fast.optBoolean("ultrafast_supported")) add(Option("ultrafast", ultra))
        }
        Picker(Res.string.thopt_fast, choices, controls?.opt("fast")?.takeUnless { it === JSONObject.NULL }, enabled) { update("fast", it) }
    }
    if (model.optJSONObject("reasoning_mode")?.optBoolean("supported") == true) {
        val choices = listOf(default, Option("standard", stringResource(Res.string.thopt_standard)), Option("pro", "Pro"))
        Picker(Res.string.thopt_reasoning, choices, controls?.value("reasoning_mode"), enabled) { update("reasoning_mode", it) }
    }
}

@Composable
internal fun ThreadOptions(api: WorkspaceApi, thread: WorkspaceThread?, worker: Boolean, onThread: (WorkspaceThread) -> Unit) {
    val owner = if (worker) requireNotNull(thread) else null
    val target = thread.takeUnless { worker }
    var reload by remember { mutableIntStateOf(0) }
    key(api, thread?.id, worker, reload) {
        var catalog by remember { mutableStateOf<Catalog?>(null) }
        var error by remember { mutableStateOf<ChatIssue?>(null) }
        LaunchedEffect(Unit) {
            chatRequest({ error = it }) {
                val detail = target?.let { api.request("/api${it.webPath()}") }
                val selectors = api.request("/api/selectors")
                val projects = JSONArray(api.response("/api/projects", null, "GET"))
                catalog = Catalog(selectors, projects, detail)
            }
        }
        val loaded = catalog
        if (loaded == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                error?.let { RetryIssue(it) { reload++ } } ?: CircularProgressIndicator()
            }
        } else OptionsForm(api, loaded, owner, onThread) { reload++ }
    }
}

@Composable
private fun OptionsForm(api: WorkspaceApi, catalog: Catalog, owner: WorkspaceThread?, onThread: (WorkspaceThread) -> Unit, reload: () -> Unit) {
    val detail = catalog.detail
    val summary = detail?.optJSONObject("thread")
    val existing = summary?.optJSONObject("configuration")
    val creating = detail == null
    val role = summary?.value("role")
    val path = summary?.let { "/api${it.thread().webPath()}" } ?: "/api/threads"
    val ownerQuery = owner?.let { "?coordinator_thread_id=${encodePath(it.id)}" }.orEmpty()
    val editable = creating || (existing?.optJSONObject("agent_source")?.value("kind") in setOf("agent", "acp_agent") &&
        summary?.value("parent_thread_id") == null && summary?.value("app_id") == null && summary?.optBoolean("archived") != true)
    val scope = rememberCoroutineScope()
    var changes by remember { mutableStateOf<Map<String, Any>>(emptyMap()) }
    var title by remember { mutableStateOf("") }
    var coordinator by remember { mutableStateOf(role == "coordinator") }
    var saving by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var confirm by remember { mutableStateOf<Confirmation?>(null) }
    var previewAttempt by remember { mutableIntStateOf(0) }
    var preview by remember(changes, previewAttempt) { mutableStateOf<JSONObject?>(null) }
    var lastPreview by remember { mutableStateOf<JSONObject?>(null) }
    var previewIssue by remember(changes, previewAttempt) { mutableStateOf<ChatIssue?>(null) }
    val patch = remember(changes) { JSONObject(changes) }
    if (creating) LaunchedEffect(changes, previewAttempt) {
        chatRequest({ previewIssue = it }) {
            preview = api.request("$path/configuration-preview$ownerQuery", patch).getJSONObject("configuration")
            lastPreview = preview
        }
    }
    // Keep the last valid preview visible after a rejected edit so resource fields remain editable.
    // The create action below still requires a fresh, successful preview.
    val config = existing ?: preview ?: lastPreview
    val dirty = changes.isNotEmpty()
    val actions = !dirty && !saving
    fun runAction(block: suspend () -> Unit) {
        if (saving) return
        saving = true
        issue = null
        scope.launch {
            try { chatRequest({ issue = it }, block) } finally { saving = false }
        }
    }
    fun write(url: String, body: JSONObject, method: String = "POST") = runAction {
        val result = api.request(url, body, method)
        onThread((result.optJSONObject("thread") ?: result).thread())
    }
    fun change(field: String, value: Any?) {
        val before = when (field) {
            "agent_id" -> existing?.optJSONObject("agent_source")?.value("id")
            else -> existing?.opt(field)
        }
        var next = changes
        if (field == "agent_id" || field == "default_model_id" || (creating && field == "project_id")) {
            next = next - "model_controls"
        }
        if (field == "agent_id" && catalog.selectors.optJSONArray("agents")?.rows()?.any {
                it.value("agent_id") == value && it.value("kind") == "acp_agent"
            } == true) {
            next = if (creating || existing?.value("default_model_id") == null) next - "default_model_id"
                else next + ("default_model_id" to JSONObject.NULL)
        }
        // Omitted creation fields inherit defaults. A JSON null explicitly selects no project.
        changes = if (value === null || (!creating && value.toString() == before.toString())) next - field
            else next + (field to value)
        issue = null
    }
    val project = if (patch.has("project_id")) patch.value("project_id") else config?.value("project_id")
    val projectAvailable = project != null && catalog.projects.rows().any { it.value("project_id") == project }
    val agentId = patch.value("agent_id") ?: config?.optJSONObject("agent_source")?.value("id")
    val agent = catalog.selectors.optJSONArray("agents")?.rows()?.find { it.value("agent_id") == agentId }
    val external = agent?.value("kind") == "acp_agent"
    val environment = patch.value("environment_profile_id") ?: config?.value("environment_profile_id")
    val requiresHost = external && environment != "environment-native"
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (creating) {
                owner?.let { Caption(stringResource(Res.string.thopt_owner, it.title ?: it.id)) }
                A13nTextField(title, { if (it.length <= 200) title = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.thopt_title)) }, singleLine = true)
            } else if (summary != null) {
                Text(summary.thread().let { it.title ?: it.id }, style = MaterialTheme.typography.titleMedium, maxLines = 3,
                    overflow = TextOverflow.Ellipsis)
                if (!editable) Caption(stringResource(Res.string.thopt_read_only))
            }
            val enabled = editable && !saving
            SelectionFields(catalog, config, patch, agent, agentId, project, environment, enabled,
                owner == null && (creating || role == "ordinary"), ::change)
            if (requiresHost) Caption(stringResource(Res.string.thopt_external))
            if (creating && owner == null) {
                Toggle(Res.string.thopt_coordinator, coordinator, enabled) { coordinator = it }
                if (coordinator && !projectAvailable && preview != null) Caption(stringResource(Res.string.thopt_project_required))
            }
            if (creating) {
                previewIssue?.let { RetryIssue(it) { previewAttempt++ } }
                if (preview == null && previewIssue == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (config != null) {
                Resources(catalog.selectors, config, patch, enabled, creating, ::change)
                if (preview != null || (!creating && !dirty)) {
                    val query = if (owner != null) ownerQuery else "?coordinator=$coordinator"
                    Skills(api, if (creating) "$path/skills-preview$query" else "$path/skills$query", patch.takeIf { creating })
                }
            }
            if (detail != null && summary != null && existing != null) {
                if (editable && projectAvailable) {
                    Section(Res.string.thopt_project)
                    for ((endpoint, label) in listOf("project-defaults" to Res.string.thopt_apply, "project-environments" to Res.string.thopt_apply_env)) {
                        val version = existing.optLong("version")
                        A13nTextButton(enabled = actions, onClick = {
                            runAction {
                                val response = api.request("$path/$endpoint")
                                if (response.getLong("expected_version") != version) {
                                    issue = ChatIssue(Res.string.thopt_changed)
                                } else {
                                    val current = response.getJSONObject("current")
                                    val replacement = response.getJSONObject("replacement")
                                    val diff = replacement.keys().asSequence().filter { name ->
                                        name != "version" && replacement.opt(name)?.toString() != current.opt(name)?.toString()
                                    }.joinToString("\n\n") { name -> "$name\n${current.opt(name)} → ${replacement.opt(name)}" }
                                    val body = JSONObject().put("expected_version", version).put("defaults_digest", response.getString("defaults_digest"))
                                    if (diff.isEmpty()) issue = ChatIssue(Res.string.thopt_unchanged)
                                    else confirm = Confirmation(label, diff) { write("$path/$endpoint", body) }
                                }
                            }
                        }) { Text(stringResource(label)) }
                    }
                }
                val continuation = detail.value("continuation_id")
                val inactive = summary.optJSONObject("root_activity")?.value("state") == "inactive"
                if (role == "coordinator") {
                    Section(Res.string.thopt_coordinator)
                    val auto = summary.optBoolean("auto_followup")
                    val autoText = stringResource(if (auto) Res.string.thopt_auto_off else Res.string.thopt_auto_on)
                    Toggle(Res.string.thopt_auto, auto, actions && editable) { checked ->
                        confirm = Confirmation(Res.string.thopt_auto, autoText) {
                            write("$path/coordinator", JSONObject().put("auto_followup", checked), "PATCH")
                        }
                    }
                    val goal = summary.optJSONObject("goal")
                    if (goal != null) {
                        Text(goal.optString("objective"))
                        Caption(stringResource(Res.string.thopt_goal, goal.optString("status"), goal.optInt("iteration"), goal.optInt("max_iterations")))
                        if (inactive && continuation != null && goal.value("status") == "waiting") {
                            val cancel = stringResource(Res.string.thopt_cancel_text)
                            A13nTextButton(enabled = actions, onClick = {
                                confirm = Confirmation(Res.string.thopt_cancel_goal, cancel) {
                                    write("$path/cancel-goal", JSONObject().put("expected_continuation_id", continuation))
                                }
                            }) { Text(stringResource(Res.string.thopt_cancel_goal)) }
                        }
                    }
                    Workers(api, summary.getString("thread_id"), actions, onThread)
                } else if (role == "worker") {
                    summary.value("coordinator_thread_id")?.let { id ->
                        A13nTextButton(enabled = actions, onClick = { onThread(WorkspaceThread(id, null)) }) { Text(stringResource(Res.string.thopt_open_owner)) }
                    }
                } else if (editable && projectAvailable && inactive && summary.isNull("schedule_id") && detail.optJSONArray("deferred_requests")?.length() == 0) {
                    val explanation = stringResource(Res.string.thopt_promote_text)
                    A13nTextButton(enabled = actions, onClick = {
                        confirm = Confirmation(Res.string.thopt_promote, explanation) { write("$path/coordinator", JSONObject()) }
                    }) { Text(stringResource(Res.string.thopt_promote)) }
                }
                Section(Res.string.thopt_usage)
                Usage(api, path)
                if (continuation != null && detail.optJSONArray("available_actions")?.strings()?.contains("clear_context") == true) {
                    val warning = stringResource(Res.string.thopt_clear_text)
                    A13nTextButton(enabled = actions, onClick = {
                        confirm = Confirmation(Res.string.thopt_clear, warning) {
                            write("$path/clear-context", JSONObject().put("expected_continuation_id", continuation))
                        }
                    }) { Text(stringResource(Res.string.thopt_clear), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        issue?.let { problem ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChatIssueText(problem, Modifier.weight(1f))
                if (!creating) A13nTextButton(onClick = reload, enabled = !saving) { Text(stringResource(Res.string.thopt_reload)) }
            }
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (creating || dirty) Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (dirty) A13nTextButton(enabled = !saving, onClick = { changes = emptyMap(); issue = null }) { Text(stringResource(Res.string.thopt_reset)) }
            A13nButton(modifier = Modifier.weight(1f), enabled = !saving && !requiresHost && (preview != null && previewIssue == null || existing != null) && (!creating || !coordinator || projectAvailable), onClick = {
                if (creating) {
                    val body = JSONObject().put("defaults", patch).put("coordinator", coordinator)
                    owner?.let { body.put("coordinator_thread_id", it.id) }
                    if (title.isNotBlank()) body.put("title", title.trim())
                    write(path, body)
                } else if (existing != null) {
                    write("$path/configuration", JSONObject().put("expected_version", existing.getLong("version")).put("patch", patch), "PATCH")
                }
            }) { Text(stringResource(if (!creating) Res.string.chat_save else if (owner == null) Res.string.thopt_create else Res.string.thopt_create_worker)) }
        }
    }
    confirm?.let { dialog ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(stringResource(dialog.title)) },
            text = { Text(dialog.text, Modifier.verticalScroll(rememberScrollState())) },
            dismissButton = { A13nTextButton(onClick = { confirm = null }) { Text(stringResource(Res.string.action_cancel)) } },
            confirmButton = { A13nButton(enabled = !saving, onClick = { confirm = null; dialog.accept() }) { Text(stringResource(Res.string.action_ok)) } })
    }
}
