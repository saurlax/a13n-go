package com.saurlax.a13ngo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
private fun Section(title: Int) {
    Text(stringResource(title), Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun ResourceHint(label: Int) {
    Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ResourceDraft.fieldText(path: String, label: Int, lines: Int = 1, locked: Boolean = false) {
    OutlinedTextField(field(path)?.toString().orEmpty(), { set(path, it.ifEmpty { null }) }, Modifier.fillMaxWidth(),
        readOnly = locked, label = { Text(stringResource(label)) }, singleLine = lines == 1, minLines = lines,
        maxLines = if (lines == 1) 1 else 16)
}

@Composable
private fun ResourceDraft.number(path: String, label: Int, decimal: Boolean = false) {
    var input by remember(path) { mutableStateOf(field(path)?.toString().orEmpty()) }
    OutlinedTextField(input, {
        input = it
        val value = if (decimal) it.toDoubleOrNull()?.takeIf { n -> n.isFinite() } else it.toLongOrNull()
        if (it.isNotBlank() && value == null) invalid[path] = true else invalid.remove(path)
        set(path, value)
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true, isError = path in invalid)
}

@Composable
private fun Choice(label: Int, current: String, options: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Text(stringResource(label), Modifier.weight(1f))
            Text(current.ifEmpty { stringResource(R.string.cr_inherit) })
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem({ Text(option.ifEmpty { stringResource(R.string.cr_inherit) }) }, {
                    open = false
                    if (option != current) select(option)
                })
            }
        }
    }
}

@Composable
private fun ResourceDraft.select(path: String, label: Int, vararg options: String) {
    Choice(label, field(path)?.toString().orEmpty(), options.toList()) { set(path, it.ifEmpty { null }) }
}

@Composable
private fun ResourceDraft.Arguments(path: String, inherit: Boolean) {
    val current = field(path) as? List<*>
    val args = current.orEmpty()
    Section(R.string.cr_args)
    args.forEachIndexed { index, arg ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(arg.toString(), { value ->
                set(path, args.mapIndexed { position, item -> if (position == index) value else item })
            }, Modifier.weight(1f), label = { Text(stringResource(R.string.cr_argument, index + 1)) }, maxLines = 5)
            TextButton(onClick = { set(path, args.toMutableList().apply { removeAt(index) }) }) {
                Text(stringResource(R.string.cr_delete))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { set(path, args + "") }) { Text(stringResource(R.string.cr_add)) }
        if (inherit) {
            FilterChip(current == null, { set(path, null) }, { Text(stringResource(R.string.cr_inherit)) })
            FilterChip(current?.isEmpty() == true, { set(path, emptyList<String>()) }, { Text(stringResource(R.string.cr_none)) })
        }
    }
}

@Composable
private fun ResourceDraft.lines(path: String, label: Int, paths: Boolean = false) {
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
        supportingText = { Text(stringResource(R.string.cr_lines)) })
    if (!paths) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(list == null, { input = ""; set(path, null) }, { Text(stringResource(R.string.cr_inherit)) })
            FilterChip(list?.isEmpty() == true, { input = ""; set(path, emptyList<String>()) }, { Text(stringResource(R.string.cr_none)) })
        }
    }
}

@Composable
private fun ResourceDraft.reference(path: String, label: Int, ids: List<String>, labels: Map<String, ResourceLabel>, many: Boolean = false) {
    val selected = if (many) (field(path) as? List<*>)?.map { it.toString() } else field(path)?.let { listOf(it.toString()) }
    var open by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(when {
                selected == null -> stringResource(R.string.cr_inherit)
                selected.isEmpty() -> stringResource(R.string.cr_none)
                else -> selected.joinToString { labels[it]?.name ?: it }
            }, color = MaterialTheme.colorScheme.primary)
        }
    }
    if (!open) return
    var choice by remember { mutableStateOf(selected) }
    var search by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(label)) }, text = {
        Column {
            OutlinedTextField(search, { search = it }, singleLine = true, label = { Text(stringResource(R.string.cr_search)) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(choice == null, { choice = null }, { Text(stringResource(R.string.cr_inherit)) })
                if (many) FilterChip(choice?.isEmpty() == true, { choice = emptyList() }, { Text(stringResource(R.string.cr_none)) })
            }
            LazyColumn(Modifier.heightIn(max = 340.dp)) {
                items((ids + selected.orEmpty()).distinct().filter { it.contains(search, true) || labels[it]?.name?.contains(search, true) == true }, key = { it }) { id ->
                    val checked = id in choice.orEmpty()
                    Row(Modifier.fillMaxWidth().clickable {
                        choice = if (!many) listOf(id) else if (checked) choice.orEmpty() - id else choice.orEmpty() + id
                    }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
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
        TextButton({ set(path, if (many) choice else choice?.firstOrNull()); open = false }) { Text(stringResource(android.R.string.ok)) }
    }, dismissButton = { TextButton({ open = false }) { Text(stringResource(android.R.string.cancel)) } })
}

@Composable
private fun ResourceDraft.yaml(path: String, label: Int, list: Boolean = false) {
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
        supportingText = { Text(if (path in invalid) stringResource(R.string.cr_yaml_key, key) else "YAML · $key") })
}

@Composable
private fun ResourceDraft.ModelFields(sources: List<ResourceSource>, labels: Map<String, ResourceLabel>) {
    fieldText("description", R.string.cr_description, 2)
    fieldText("route", R.string.cr_route)
    fieldText("base_model", R.string.cr_base_model)
    Section(R.string.cr_auth)
    val auth = field("authentication.kind")?.toString().orEmpty()
    Choice(R.string.cr_method, auth, listOf("api_key", "chatgpt_subscription", "codex_subscription", "grok_subscription", "copilot_subscription", "plugin_subscription")) {
        set("authentication", mapOf("kind" to it))
    }
    if (auth == "api_key") {
        ResourceHint(R.string.cr_no_key)
        val env = field("authentication.env") != null
        Choice(R.string.cr_source, if (env) "env" else "credential_ref", listOf("credential_ref", "env")) {
            set("authentication", mapOf("kind" to auth, it to ""))
        }
        val key = if (env) "authentication.env" else "authentication.credential_ref"
        OutlinedTextField(field(key)?.toString().orEmpty(), { set(key, it) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(if (env) R.string.cr_env else R.string.cr_reference)) })
    }
    if (auth == "plugin_subscription") fieldText("authentication.provider", R.string.cr_provider)
    if (auth in listOf("codex_subscription", "grok_subscription", "plugin_subscription")) {
        reference("authentication.group", R.string.cr_group, sources.filter { it.kind == "subscription_group" }.map { it.id }, labels)
    }
    Section(R.string.cr_model_advanced)
    fieldText("model_configuration.base_url", R.string.cr_endpoint)
    number("settings.temperature", R.string.cr_temperature, decimal = true)
    number("settings.max_tokens", R.string.cr_max_tokens)
    val legacy = remember { "context_window" in field("model_characteristics").resourceMap() }
    number(if (legacy) "model_characteristics.context_window" else "model_characteristics.context_window_tokens", R.string.cr_context)
    number("model_characteristics.proactive_context_management_threshold", R.string.cr_proactive, decimal = true)
    number("model_characteristics.compact_threshold", R.string.cr_compact, decimal = true)
    lines("model_characteristics.capabilities", R.string.cr_media)
    ResourceHint(R.string.cr_model_yaml)
}

@Composable
private fun ResourceDraft.Capabilities() {
    val capabilities = (data["capabilities"] as? List<*>).orEmpty()
    val skills = capabilities.firstOrNull { it.resourceMap()["capability"] == "skills" }?.resourceMap()
    val available = remember { capabilities }
    var savedSkills by remember { mutableStateOf(skills ?: mapOf("capability" to "skills")) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.cr_skills), Modifier.weight(1f))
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
        }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.cr_skill_roots)) }, minLines = 2, maxLines = 6,
            supportingText = { Text(stringResource(R.string.cr_lines)) })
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
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.cr_capabilities)) }, minLines = 3, maxLines = 10,
        isError = "capabilities" in invalid, supportingText = { Text(stringResource(R.string.cr_cap_hint)) })
}

@Composable
private fun ResourceDraft.McpFields() {
    if (toolDigest == null) {
        Section(R.string.cr_transport)
        val remote = "url" in field("transport").resourceMap()
        Choice(R.string.cr_transport, if (remote) "HTTP" else "stdio", listOf("HTTP", "stdio")) {
            invalid.keys.filter { key -> key.startsWith("transport.") }.forEach { key -> invalid.remove(key) }
            set("transport", mapOf((if (it == "HTTP") "url" else "command") to ""))
        }
        ResourceHint(if (omittedSecrets) R.string.cr_omitted else R.string.cr_keep_saved)
        if (remote) {
            OutlinedTextField(field("transport.url")?.toString().orEmpty(), { set("transport.url", it) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(stringResource(R.string.cr_url)) })
            number("transport.init_timeout_seconds", R.string.cr_timeout, decimal = true)
            yaml("transport.headers", R.string.cr_headers)
            yaml("transport.oauth", R.string.cr_oauth)
        } else {
            fieldText("transport.command", R.string.cr_command)
            Arguments("transport.arguments", inherit = false)
            yaml("transport.environment", R.string.cr_variables)
        }
        Choice(R.string.cr_roots_access, field("expose_roots")?.toString().orEmpty(), listOf("", "true", "false")) {
            set("expose_roots", it.toBooleanStrictOrNull())
        }
        select("on_error", R.string.cr_on_error, "skip", "raise")
        yaml("object_ref_tools", R.string.cr_refs)
    }
    Section(R.string.cr_tools)
    if (!connection) lines("tools", R.string.cr_tools)
    fieldText("authority", R.string.cr_authority)
    OutlinedTextField(field("tool_prefix")?.toString().orEmpty(), { set("tool_prefix", it.toBooleanStrictOrNull() ?: it.ifEmpty { null }) },
        Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.cr_prefix)) }, singleLine = true,
        supportingText = { Text(stringResource(R.string.cr_prefix_hint)) })
}

@Composable
internal fun ResourceDraft.ResourceFields(sources: List<ResourceSource>, labels: Map<String, ResourceLabel>) {
    fun ids(vararg kinds: String) = sources.filter { it.kind in kinds }.map { it.id }
    if (kind != "root" && toolDigest == null) {
        fieldText("name", R.string.cr_name, locked = !nameEditable)
        fieldText("id", R.string.cr_id, locked = source != null)
        if (source == null) ResourceHint(R.string.cr_id_hint)
    }
    when (kind) {
        "model" -> ModelFields(sources, labels)
        "agent", "acp_agent" -> {
            fieldText("description", R.string.cr_description, 2)
            if (kind == "agent") reference("model", R.string.cr_model, ids("model"), labels)
            fieldText("instructions", R.string.cr_prompt, 5)
            if (kind == "agent") {
                Section(R.string.cr_tools)
                Capabilities()
                lines("tools", R.string.cr_tools)
                yaml("tool_search", R.string.cr_tool_search)
                yaml("subagents", R.string.cr_subagents, list = true)
                reference("harness_plugins", R.string.cr_plugins, ids("harness_plugin"), labels, many = true)
            } else {
                Section(R.string.cr_acp)
                select("preset", R.string.cr_preset, "custom", "antigravity", "claude_code", "codex", "gemini_cli", "github_copilot", "opencode", "goose", "kimi_cli")
                fieldText("command", R.string.cr_command)
                Arguments("args", inherit = true)
                yaml("default_options", R.string.cr_default_options)
            }
            reference("mcp_servers", R.string.cr_mcp, ids("mcp_server"), labels, many = true)
        }
        "root", "project" -> {
            if (kind == "project") {
                number("position", R.string.cr_position)
                lines("roots", R.string.cr_directories, paths = true)
            }
            Section(R.string.cr_defaults)
            if (kind == "root") reference("defaults.project", R.string.cr_project, ids("project"), labels)
            reference("defaults.agent", R.string.cr_agent, ids("agent", "acp_agent"), labels)
            reference("defaults.environment_profile", R.string.cr_environment, (ids("environment_profile") + labels.keys.filter { it.startsWith("environment-") }).distinct(), labels)
            if (kind == "project") {
                yaml("defaults.environment_bindings", R.string.cr_bindings, list = true)
                fieldText("defaults.default_environment", R.string.cr_default_environment)
                lines("defaults.browser_bindings", R.string.cr_browsers)
            }
            reference("defaults.mcp_servers", R.string.cr_mcp, ids("mcp_server"), labels, many = true)
            reference("defaults.harness_plugins", R.string.cr_plugins, ids("harness_plugin"), labels, many = true)
            reference("defaults.environment_run_extensions", R.string.cr_extensions, ids("environment_run_extension"), labels, many = true)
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
            if (data["provider_key"] == "direct_local") ResourceHint(R.string.cr_full_control)
            fieldText("provider_key", R.string.cr_provider)
            yaml("provider_configuration", R.string.cr_provider_config)
            fieldText("adapter_key", R.string.cr_adapter)
            yaml("adapter_configuration", R.string.cr_adapter_config)
        }
        "mcp_server" -> McpFields()
    }
}
