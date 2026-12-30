package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.json.JSONException
import org.json.JSONObject
import org.yaml.snakeyaml.error.YAMLException

private data class SkillAgent(val id: String, val name: String, val path: String) {
    val endpoint get() = "/api/configuration/sources/${encodePath(path).replace("%2F", "/")}"
}

private data class SkillSource(val digest: String, val config: Map<String, Any?>, val writable: Boolean) {
    val entries = config["capabilities"] as? List<*> ?: emptyList<Any>()
    val entry = entries.firstOrNull { (it as? Map<*, *>)?.get("capability") == "skills" } as? Map<*, *>
    private val settings = entry?.get("configuration") as? Map<*, *>
    val roots = (settings?.get("roots") as? List<*>)?.map { it.toString() }.orEmpty()

    fun withRoots(updated: List<String>): JSONObject {
        val capabilities = entries.toMutableList()
        val selection = mutableMapOf<Any?, Any?>()
        entry?.forEach { (key, value) -> selection[key] = value }
        selection["capability"] = "skills"
        selection["configuration"] = buildMap<Any?, Any?> {
            settings?.forEach { (key, value) -> put(key, value) }
            put("roots", updated)
        }
        if (entry == null) capabilities.add(selection) else capabilities[entries.indexOf(entry)] = selection
        return JSONObject().put("expected_source_digest", digest)
            .put("content", dumpConfig(config + ("capabilities" to capabilities)))
    }
}

private suspend fun <T> skillYaml(block: () -> T): T = withContext(Dispatchers.Default) {
    try { block() } catch (_: YAMLException) {
        throw JSONException("Invalid agent YAML")
    } catch (_: IllegalArgumentException) {
        throw JSONException("Unsupported agent YAML")
    }
}

@Composable
internal fun ExtensionSkills(api: WorkspaceApi, actions: ExtensionActions) {
    var agents by remember { mutableStateOf<List<SkillAgent>?>(null) }
    var selected by remember { mutableStateOf<SkillAgent?>(null) }
    var source by remember { mutableStateOf<SkillSource?>(null) }
    var catalog by remember { mutableStateOf<List<JSONObject>?>(null) }
    var query by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var edit by remember { mutableStateOf(false) }
    suspend fun load(agent: SkillAgent) {
        selected = agent
        source = null
        catalog = null
        // A source that cannot be safely rewritten can still have a usable catalog.
        chatRequest({ actions.issue = it }) {
            val doc = api.request(agent.endpoint)
            if (doc.getString("resource_kind") == "agent" && doc.getBoolean("content_available")) {
                val config = skillYaml { parseConfig(doc.getString("content")) }
                if (config["kind"] != "agent" || config["id"] != agent.id) throw JSONException("Agent changed")
                source = SkillSource(doc.getString("source_digest"), config, doc.getBoolean("writable"))
            }
        }
        catalog = api.request("/api/threads/skills-preview", JSONObject().put("agent_id", agent.id))
            .getJSONArray("items").objects()
    }
    LaunchedEffect(actions.revision) {
        actions.run {
            val options = api.request("/api/selectors").getJSONArray("agents").objects()
                .filter { it.getString("kind") == "agent" }.map {
                    SkillAgent(it.getString("agent_id"), it.getString("name"), it.getString("source_path"))
                }
            agents = options
            val previous = options.find { it.id == selected?.id }
            if (options.isNotEmpty()) {
                var choice = previous ?: options.first()
                if (previous == null && options.size > 1) chatRequest({ actions.issue = it }) {
                    val default = api.setup().defaultAgentId
                    options.find { it.id == default }?.let { choice = it }
                }
                load(choice)
            } else {
                selected = null
                source = null
                catalog = null
            }
        }
    }
    val current = selected
    val config = source
    val options = agents ?: return
    val filtered = remember(catalog, query) {
        catalog?.filter { item -> query.isBlank() || listOf("name", "description", "source_id", "logical_path").any {
            item.getString(it).contains(query.trim(), ignoreCase = true)
        } }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (current == null) {
            if (options.isEmpty()) item { ExtensionNote(stringResource(Res.string.ext_no_agents)) }
            return@LazyColumn
        }
        item {
            ExtensionChoice(stringResource(Res.string.ext_agent, current.name), options.map { "${it.name} · ${it.id}" }, !actions.busy) {
                query = ""
                actions.run { load(options[it]) }
            }
        }
        if (config != null) item {
            ExtensionNote(stringResource(if (config.entry == null) Res.string.ext_skills_off else Res.string.ext_skills_on))
            if (config.writable) A13nTextButton({ edit = true }, enabled = !actions.busy) {
                Text(stringResource(if (config.entry == null) Res.string.ext_enable else Res.string.ext_roots))
            }
        }
        if (filtered != null) {
            if (!catalog.isNullOrEmpty()) item {
                A13nTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(Res.string.ext_search)) })
            }
            if (filtered.isEmpty()) item {
                ExtensionNote(stringResource(if (query.isBlank()) Res.string.ext_no_skills else Res.string.ext_no_results))
            }
            items(filtered, key = { it.getString("item_id") }) { skill ->
                Column(Modifier.fillMaxWidth().rowAction { detail = skill }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(skill.getString("name"), style = MaterialTheme.typography.titleMedium)
                    Text(skill.getString("description"), style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    ExtensionNote(skill.getString("source_id"))
                }
                HorizontalDivider()
            }
        }
    }
    detail?.let { item ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text(item.getString("name"), maxLines = 3, overflow = TextOverflow.Ellipsis) },
            text = {
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(item.getString("description"))
                        ExtensionNote(item.getString("source_id"))
                        ExtensionNote(item.getString("logical_path"))
                    }
                }
            }, confirmButton = { A13nTextButton({ detail = null }) { Text(stringResource(Res.string.action_ok)) } })
    }
    if (edit && current != null && config != null) {
        var rootsText by remember { mutableStateOf(config.roots.joinToString("\n")) }
        val roots = rootsText.lines().filterNot { it.isBlank() }
        val invalid = roots.size > 128 || roots.distinct().size != roots.size
        val title = stringResource(if (config.entry == null) Res.string.ext_enable else Res.string.ext_roots)
        AlertDialog(onDismissRequest = { edit = false }, title = { Text(title) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(current.name)
                ExtensionNote(stringResource(Res.string.ext_root_help))
                A13nTextField(rootsText, { rootsText = it }, minLines = 3, maxLines = 6, isError = invalid,
                    label = { Text(stringResource(Res.string.ext_paths)) })
                if (invalid) Text(stringResource(Res.string.ext_invalid_paths), color = MaterialTheme.colorScheme.error)
                ExtensionNote(current.path)
            }
        }, confirmButton = {
            A13nTextButton({
                edit = false
                actions.run {
                    val body = skillYaml { config.withRoots(roots) }
                    api.request("/api/configuration/validate?path=${encodePath(current.path)}", body)
                    api.request(current.endpoint, body, "PUT")
                    load(current)
                }
            }, enabled = !invalid && (config.entry == null || roots != config.roots)) {
                Text(stringResource(Res.string.ext_save))
            }
        }, dismissButton = { A13nTextButton({ edit = false }) { Text(stringResource(Res.string.action_cancel)) } })
    }
}
