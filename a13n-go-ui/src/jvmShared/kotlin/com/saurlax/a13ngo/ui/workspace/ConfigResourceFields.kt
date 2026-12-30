package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
private fun Section(title: StringResource) {
    Text(stringResource(title), Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun ResourceHint(label: StringResource) {
    Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ResourceDraft.fieldText(path: String, label: StringResource, lines: Int = 1, locked: Boolean = false) {
    OutlinedTextField(field(path)?.toString().orEmpty(), { set(path, it.ifEmpty { null }) }, Modifier.fillMaxWidth(),
        readOnly = locked, label = { Text(stringResource(label)) }, singleLine = lines == 1, minLines = lines,
        maxLines = if (lines == 1) 1 else 16)
}

@Composable
private fun ResourceDraft.number(path: String, label: StringResource, decimal: Boolean = false) {
    var input by remember(path) { mutableStateOf(field(path)?.toString().orEmpty()) }
    OutlinedTextField(input, {
        input = it
        val value = if (decimal) it.toDoubleOrNull()?.takeIf { n -> n.isFinite() } else it.toLongOrNull()
        if (it.isNotBlank() && value == null) invalid[path] = true else invalid.remove(path)
        set(path, value)
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true, isError = path in invalid)
}

@Composable
private fun Choice(label: StringResource, current: String, options: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(label), Modifier.weight(1f))
            Text(current.ifEmpty { stringResource(Res.string.cr_inherit) })
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem({ Text(option.ifEmpty { stringResource(Res.string.cr_inherit) }) }, {
                    open = false
                    if (option != current) select(option)
                })
            }
        }
    }
}

@Composable
private fun ResourceDraft.select(path: String, label: StringResource, vararg options: String) {
    Choice(label, field(path)?.toString().orEmpty(), options.toList()) { set(path, it.ifEmpty { null }) }
}

@Composable
private fun ResourceDraft.Arguments(path: String, inherit: Boolean) {
    val current = field(path) as? List<*>
    val args = current.orEmpty()
    Section(Res.string.cr_args)
    args.forEachIndexed { index, arg ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(arg.toString(), { value ->
                set(path, args.mapIndexed { position, item -> if (position == index) value else item })
            }, Modifier.weight(1f), label = { Text(stringResource(Res.string.cr_argument, index + 1)) }, maxLines = 5)
            TextButton(onClick = { set(path, args.toMutableList().apply { removeAt(index) }) }) {
                Text(stringResource(Res.string.cr_delete))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { set(path, args + "") }) { Text(stringResource(Res.string.cr_add)) }
        if (inherit) {
            FilterChip(current == null, { set(path, null) }, { Text(stringResource(Res.string.cr_inherit)) })
            FilterChip(current?.isEmpty() == true, { set(path, emptyList<String>()) }, { Text(stringResource(Res.string.cr_none)) })
        }
    }
}

@Composable
private fun ResourceDraft.lines(path: String, label: StringResource, paths: Boolean = false) {
    val list = field(path) as? List<*>
    val originals = remember(path) { if (paths) list.orEmpty().map { it.resourceMap() } else emptyList() }
    var input by remember(path) { mutableStateOf(list.orEmpty().joinToString("\n") { if (paths) it.resourceMap()["path"].toString() else it.toString() }) }
    OutlinedTextField(input, { text ->
        input = text
        val entries = text.lines().filter { it.isNotBlank() }
        set(path, when {
            paths -> entries.mapIndexed { index, entry ->
                val existing = originals.firstOrNull { it["path"] == entry }
                    ?: originals.getOrNull(index)?.takeIf { it["path"]?.toString().orEmpty() !in entries }
                existing.orEmpty() + ("path" to entry)
            }
            else -> entries
        })
    }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 8, label = { Text(stringResource(label)) },
        supportingText = { Text(stringResource(Res.string.cr_lines)) })
    if (!paths) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(list == null, { input = ""; set(path, null) }, { Text(stringResource(Res.string.cr_inherit)) })
            FilterChip(list?.isEmpty() == true, { input = ""; set(path, emptyList<String>()) }, { Text(stringResource(Res.string.cr_none)) })
        }
    }
}

@Composable
private fun ResourceDraft.reference(path: String, label: StringResource, ids: List<String>, labels: Map<String, ResourceLabel>, many: Boolean = false) {
    val selected = if (many) (field(path) as? List<*>)?.map { it.toString() } else field(path)?.let { listOf(it.toString()) }
    var open by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(when {
                selected == null -> stringResource(Res.string.cr_inherit)
                selected.isEmpty() -> stringResource(Res.string.cr_none)
                else -> selected.joinToString { labels[it]?.name ?: it }
            }, color = MaterialTheme.colorScheme.primary)
        }
    }
    if (!open) return
    var choice by remember { mutableStateOf(selected) }
    var search by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(label)) }, text = {
        Column {
            OutlinedTextField(search, { search = it }, singleLine = true, label = { Text(stringResource(Res.string.cr_search)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(choice == null, { choice = null }, { Text(stringResource(Res.string.cr_inherit)) })
                if (many) FilterChip(choice?.isEmpty() == true, { choice = emptyList() }, { Text(stringResource(Res.string.cr_none)) })
            }
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                items((ids + selected.orEmpty()).distinct().filter { it.contains(search, true) || labels[it]?.name?.contains(search, true) == true }, key = { it }) { id ->
                    val checked = id in choice.orEmpty()
                    Row(Modifier.fillMaxWidth().rowAction {
                        choice = if (!many) listOf(id) else if (checked) choice.orEmpty() - id else choice.orEmpty() + id
                    }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (many) Checkbox(checked, null) else RadioButton(checked, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(labels[id]?.name ?: id)
                            if (id in labels) Text(id, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton({ set(path, if (many) choice else choice?.firstOrNull()); open = false }) { Text(stringResource(Res.string.action_ok)) }
    }, dismissButton = { TextButton({ open = false }) { Text(stringResource(Res.string.action_cancel)) } })
}

@Composable
private fun ResourceDraft.yaml(path: String, label: StringResource, list: Boolean = false) {
    val key = path.substringAfterLast('.')
    var input by remember(path) { mutableStateOf(field(path)?.let { dumpConfig(mapOf(key to it)) }.orEmpty()) }
    OutlinedTextField(input, { text ->
        input = text
        dirty = true
        try {
            val block = if (text.isBlank()) emptyMap() else parseConfig(text)
            val value = block[key]
            if (text.isNotBlank()) require(block.keys == setOf(key) && if (list) value is List<*> else value is Map<*, *>)
            invalid.remove(path)
            set(path, value)
        } catch (_: IllegalArgumentException) {
            invalid[path] = true
        }
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, minLines = 2, maxLines = 12,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), isError = path in invalid,
        placeholder = { Text("$key: ${if (list) "[]" else "{}"}") },
        supportingText = { Text(if (path in invalid) stringResource(Res.string.cr_yaml_key, key) else "YAML · $key") })
}

@Composable
private fun ResourceDraft.ModelFields(sources: List<ResourceSource>, labels: Map<String, ResourceLabel>) {
    fieldText("description", Res.string.cr_description, 2)
    fieldText("route", Res.string.cr_route)
    fieldText("base_model", Res.string.cr_base_model)
    Section(Res.string.cr_auth)
    val auth = field("authentication.kind")?.toString().orEmpty()
    Choice(Res.string.cr_method, auth, listOf("api_key", "chatgpt_subscription", "codex_subscription", "grok_subscription", "copilot_subscription", "plugin_subscription")) {
        set("authentication", mapOf("kind" to it))
    }
    if (auth == "api_key") {
        ResourceHint(Res.string.cr_no_key)
        val env = field("authentication.env") != null
        Choice(Res.string.cr_source, if (env) "env" else "credential_ref", listOf("credential_ref", "env")) {
            set("authentication", mapOf("kind" to auth, it to ""))
        }
        val key = if (env) "authentication.env" else "authentication.credential_ref"
        OutlinedTextField(field(key)?.toString().orEmpty(), { set(key, it) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(if (env) Res.string.cr_env else Res.string.cr_reference)) })
    }
    if (auth == "plugin_subscription") fieldText("authentication.provider", Res.string.cr_provider)
    if (auth in listOf("codex_subscription", "grok_subscription", "plugin_subscription")) {
        reference("authentication.group", Res.string.cr_group, sources.filter { it.kind == "subscription_group" }.map { it.id }, labels)
    }
    Section(Res.string.cr_model_advanced)
    fieldText("model_configuration.base_url", Res.string.cr_endpoint)
    number("settings.temperature", Res.string.cr_temperature, decimal = true)
    number("settings.max_tokens", Res.string.cr_max_tokens)
    val legacy = remember { "context_window" in field("model_characteristics").resourceMap() }
    number(if (legacy) "model_characteristics.context_window" else "model_characteristics.context_window_tokens", Res.string.cr_context)
    number("model_characteristics.proactive_context_management_threshold", Res.string.cr_proactive, decimal = true)
    number("model_characteristics.compact_threshold", Res.string.cr_compact, decimal = true)
    lines("model_characteristics.capabilities", Res.string.cr_media)
    ResourceHint(Res.string.cr_model_yaml)
}

@Composable
private fun ResourceDraft.Capabilities() {
    val capabilities = (data["capabilities"] as? List<*>).orEmpty()
    val skills = capabilities.firstOrNull { it.resourceMap()["capability"] == "skills" }?.resourceMap()
    val available = remember { capabilities }
    var savedSkills by remember { mutableStateOf(skills ?: mapOf("capability" to "skills")) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.cr_skills), Modifier.weight(1f))
        Switch(skills != null, { enabled ->
            if (skills != null) savedSkills = skills
            set("capabilities", if (enabled) capabilities + listOf(savedSkills) else capabilities.filterNot { it == skills })
        })
    }
    if (skills != null) {
        val config = skills["configuration"].resourceMap()
        var roots by remember { mutableStateOf((config["roots"] as? List<*>)?.joinToString("\n").orEmpty()) }
        OutlinedTextField(roots, { input ->
            roots = input
            val next = config + ("roots" to input.lines().filter { it.isNotBlank() })
            set("capabilities", capabilities.map { if (it == skills) skills + ("configuration" to next) else it })
        }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.cr_skill_roots)) }, minLines = 2, maxLines = 6,
            supportingText = { Text(stringResource(Res.string.cr_lines)) })
    }
    val other = capabilities.filterNot { it == skills }
    var names by remember { mutableStateOf(other.joinToString("\n") { it.resourceMap()["capability"].toString() }) }
    OutlinedTextField(names, { text ->
        names = text
        val requested = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if ("skills" in requested) invalid["capabilities"] = true else invalid.remove("capabilities")
        val previous = available.groupBy { it.resourceMap()["capability"] }.mapValues { it.value.iterator() }
        val updated = requested.map { name ->
            val match = previous[name]
            if (match != null && match.hasNext()) match.next() else mapOf("capability" to name)
        }.toMutableList()
        if (skills != null) updated.add(capabilities.indexOf(skills).coerceAtMost(updated.size), skills)
        set("capabilities", updated)
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.cr_capabilities)) }, minLines = 3, maxLines = 10,
        isError = "capabilities" in invalid, supportingText = { Text(stringResource(Res.string.cr_cap_hint)) })
}

@Composable
private fun ResourceDraft.McpFields() {
    if (toolDigest == null) {
        Section(Res.string.cr_transport)
        val remote = "url" in field("transport").resourceMap()
        Choice(Res.string.cr_transport, if (remote) "HTTP" else "stdio", listOf("HTTP", "stdio")) {
            invalid.keys.filter { key -> key.startsWith("transport.") }.forEach { key -> invalid.remove(key) }
            set("transport", mapOf((if (it == "HTTP") "url" else "command") to ""))
        }
        ResourceHint(if (omittedSecrets) Res.string.cr_omitted else Res.string.cr_keep_saved)
        if (remote) {
            OutlinedTextField(field("transport.url")?.toString().orEmpty(), { set("transport.url", it) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(stringResource(Res.string.cr_url)) })
            number("transport.init_timeout_seconds", Res.string.cr_timeout, decimal = true)
            yaml("transport.headers", Res.string.cr_headers)
            yaml("transport.oauth", Res.string.cr_oauth)
        } else {
            fieldText("transport.command", Res.string.cr_command)
            Arguments("transport.arguments", inherit = false)
            yaml("transport.environment", Res.string.cr_variables)
        }
        Choice(Res.string.cr_roots_access, field("expose_roots")?.toString().orEmpty(), listOf("", "true", "false")) {
            set("expose_roots", it.toBooleanStrictOrNull())
        }
        select("on_error", Res.string.cr_on_error, "skip", "raise")
        yaml("object_ref_tools", Res.string.cr_refs)
    }
    Section(Res.string.cr_tools)
    if (!connection) lines("tools", Res.string.cr_tools)
    fieldText("authority", Res.string.cr_authority)
    OutlinedTextField(field("tool_prefix")?.toString().orEmpty(), { set("tool_prefix", it.toBooleanStrictOrNull() ?: it.ifEmpty { null }) },
        Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.cr_prefix)) }, singleLine = true,
        supportingText = { Text(stringResource(Res.string.cr_prefix_hint)) })
}

@Composable
internal fun ResourceDraft.ResourceFields(sources: List<ResourceSource>, labels: Map<String, ResourceLabel>) {
    fun ids(vararg kinds: String) = sources.filter { it.kind in kinds }.map { it.id }
    if (kind != "root" && toolDigest == null) {
        fieldText("name", Res.string.cr_name, locked = !nameEditable)
        fieldText("id", Res.string.cr_id, locked = source != null)
        if (source == null) ResourceHint(Res.string.cr_id_hint)
    }
    when (kind) {
        "model" -> ModelFields(sources, labels)
        "agent", "acp_agent" -> {
            fieldText("description", Res.string.cr_description, 2)
            if (kind == "agent") reference("model", Res.string.cr_model, ids("model"), labels)
            fieldText("instructions", Res.string.cr_prompt, 5)
            if (kind == "agent") {
                Section(Res.string.cr_tools)
                Capabilities()
                lines("tools", Res.string.cr_tools)
                yaml("tool_search", Res.string.cr_tool_search)
                yaml("subagents", Res.string.cr_subagents, list = true)
                reference("harness_plugins", Res.string.cr_plugins, ids("harness_plugin"), labels, many = true)
            } else {
                Section(Res.string.cr_acp)
                select("preset", Res.string.cr_preset, "custom", "antigravity", "claude_code", "codex", "gemini_cli", "github_copilot", "opencode", "goose", "kimi_cli")
                fieldText("command", Res.string.cr_command)
                Arguments("args", inherit = true)
                yaml("default_options", Res.string.cr_default_options)
            }
            reference("mcp_servers", Res.string.cr_mcp, ids("mcp_server"), labels, many = true)
        }
        "root", "project" -> {
            if (kind == "project") {
                number("position", Res.string.cr_position)
                lines("roots", Res.string.cr_directories, paths = true)
            }
            Section(Res.string.cr_defaults)
            if (kind == "root") reference("defaults.project", Res.string.cr_project, ids("project"), labels)
            reference("defaults.agent", Res.string.cr_agent, ids("agent", "acp_agent"), labels)
            reference("defaults.environment_profile", Res.string.cr_environment, (ids("environment_profile") + labels.keys.filter { it.startsWith("environment-") }).distinct(), labels)
            if (kind == "project") {
                yaml("defaults.environment_bindings", Res.string.cr_bindings, list = true)
                fieldText("defaults.default_environment", Res.string.cr_default_environment)
                lines("defaults.browser_bindings", Res.string.cr_browsers)
            }
            reference("defaults.mcp_servers", Res.string.cr_mcp, ids("mcp_server"), labels, many = true)
            reference("defaults.harness_plugins", Res.string.cr_plugins, ids("harness_plugin"), labels, many = true)
            reference("defaults.environment_run_extensions", Res.string.cr_extensions, ids("environment_run_extension"), labels, many = true)
        }
        "environment_profile" -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((provider, adapter) in listOf("local_envd" to "a13n.local-envd-project-root", "direct_local" to "a13n.native-project-root")) {
                    FilterChip(data["provider_key"] == provider && data["adapter_key"] == adapter, {
                        set("provider_key", provider)
                        set("adapter_key", adapter)
                    }, { Text(provider) })
                }
            }
            if (data["provider_key"] == "direct_local") ResourceHint(Res.string.cr_full_control)
            fieldText("provider_key", Res.string.cr_provider)
            yaml("provider_configuration", Res.string.cr_provider_config)
            fieldText("adapter_key", Res.string.cr_adapter)
            yaml("adapter_configuration", Res.string.cr_adapter_config)
        }
        "mcp_server" -> McpFields()
    }
}
