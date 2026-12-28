package com.saurlax.a13ngo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class SetupMode { Workspace, Model, Realtime }

private data class Connection(
    val id: String,
    val label: String,
    val apiKey: Boolean,
    val models: Map<String, String>,
    val defaultModel: String,
    val baseUrl: String?,
    val google: Boolean,
    val account: AccountProvider?,
)

// Keep custom IDs aligned with Harness computer_model_choice, not the chat catalog.
private fun liveId(google: Boolean, id: String): Boolean {
    val name = id.removePrefix("models/")
    return if (google) "-translate" !in name && (name.startsWith("gemini-4-live") ||
        name.startsWith("gemini-3.8-live") || name.startsWith("gemini-2.5-flash-native-audio") ||
        name.startsWith("gemini-robotics-er")) else name.startsWith("gpt-realtime")
}

private fun JSONObject.connections(live: Boolean): List<Connection> {
    val entries = getJSONArray("connections")
    return buildList {
        for (i in 0 until entries.length()) {
            val item = entries.getJSONObject(i)
            val apiKey = item.getString("authentication") == "api_key"
            val route = item.getString("provider")
            val google = route in setOf("google", "google-gemini", "google-gla")
            if (live && (!apiKey || !google && route !in setOf("openai", "openai-responses", "openai-chat"))) continue
            val models = linkedMapOf<String, String>()
            if (live) {
                val ids = if (google) listOf("gemini-4-live", "gemini-3.8-live") else listOf("gpt-realtime", "gpt-realtime-mini")
                ids.forEach { models[it] = it }
            }
            val suggestions = item.getJSONArray("models")
            for (j in 0 until suggestions.length()) {
                val choice = suggestions.getJSONObject(j)
                val id = choice.getString("value")
                if (!live || liveId(google, id)) models[id] = choice.getString("label")
            }
            val label = if (!live) item.getString("label") else when {
                google -> "Gemini Live"
                route == "openai-chat" -> "OpenAI-compatible · Realtime"
                else -> "OpenAI Realtime"
            }
            add(Connection(item.getString("id"), label, apiKey, models,
                if (live) models.keys.first() else item.getString("default_model"),
                if (item.optBoolean("supports_base_url")) item.getString("base_url") else null, google, item.accountProvider()))
        }
    }
}

@Composable
internal fun <T> SetupSelect(label: String, items: List<T>, current: T, enabled: Boolean, name: (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(name(current), style = MaterialTheme.typography.bodyLarge)
            }
            Text("▾")
        }
    }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false }, title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                items.forEach { option ->
                    Surface(onClick = { expanded = false; select(option) }, shape = RoundedCornerShape(12.dp),
                        color = if (current == option) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = current == option, onClick = null)
                            Text(name(option), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { expanded = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
internal fun NativeSetup(
    api: ChatApi,
    mode: SetupMode = SetupMode.Workspace,
    onBusy: (Boolean) -> Unit = {},
    onComplete: (String) -> Unit,
) = key(api, mode) {
    val live = mode == SetupMode.Realtime
    var attempt by remember { mutableIntStateOf(0) }
    var providers by remember { mutableStateOf<List<Connection>?>(null) }
    var keys by remember { mutableStateOf<List<String>>(emptyList()) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(api, mode, attempt) {
        loading = true
        issue = null
        chatRequest({ issue = it }) {
            val status = api.request("/api/setup")
            val needed = status.getBoolean("needed")
            if (mode == SetupMode.Workspace && !needed) {
                onComplete(status.getString("default_agent"))
                return@chatRequest
            }
            if (mode != SetupMode.Workspace && needed) {
                issue = ChatIssue(R.string.setup_first)
                return@chatRequest
            }
            val choices = api.modelChoices().connections(live)
            val refs = api.authKeys()
            keys = List(refs.length()) { refs.getJSONObject(it).getString("credential_ref") }
            providers = choices
        }
        loading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(if (live) R.string.live_add else R.string.native_setup_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(if (live) R.string.live_setup_hint else R.string.native_setup_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val options = providers
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            options.isNullOrEmpty() -> {
                ChatIssueText(issue ?: ChatIssue(R.string.chat_models_empty))
                TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
            }
            else -> {
                var provider by remember(options) { mutableStateOf(options.firstOrNull { it.apiKey } ?: options.first()) }
                val busy = remember { mutableStateOf(false) }
                BackHandler(enabled = busy.value) { /* Keep the publication in scope. */ }
                SetupSelect(stringResource(R.string.native_setup_provider), options, provider, !busy.value, { it.label }) { provider = it }
                key(provider.id) {
                    ModelFields(api, mode, provider, keys, onKeySaved = { keys = keys + it }, busyState = busy,
                        onBusy = onBusy, onComplete = onComplete)
                }
            }
        }
    }
}

private const val PRIMARY = "agent-primary"

private data class SetupReview(
    val scope: String,
    val fresh: Boolean,
    val environment: String,
    val agentName: String?,
    val previousDefault: String?,
    val project: String?,
    val effectiveAgent: String,
    val effectiveEnvironment: String,
    val files: Map<String, String>,
)

private suspend fun ChatApi.reviewWorkspace(status: JSONObject, selection: JSONObject): SetupReview {
    val preview = setupPreview(selection)
    if (preview.getString("agent_id") != PRIMARY) throw ChatRequestException()
    val files = preview.getJSONObject("files")
    val environment = status.getString("environment_profile")
    val project = if (status.isNull("default_project")) null else status.getString("default_project")
    // New chats inherit project overrides before workspace defaults. Do not infer
    // the effective permissions from the global profile alone.
    val overrides = project?.let { id ->
        val projects = JSONArray(response("/api/projects", null, "GET"))
        val row = projects.objects().singleOrNull { it.getString("project_id") == id } ?: throw ChatRequestException()
        row.getJSONObject("defaults")
    }
    return SetupReview(
        status.getString("draft_scope"), status.getBoolean("fresh"), environment,
        status.getJSONObject("agents").optString(PRIMARY).ifBlank { null },
        if (status.isNull("default_agent")) null else status.getString("default_agent"),
        project,
        if (overrides == null || overrides.isNull("agent")) PRIMARY else overrides.getString("agent"),
        if (overrides == null || overrides.isNull("environment_profile")) environment else overrides.getString("environment_profile"),
        files.keys().asSequence().associateWith { files.getString(it) },
    )
}

@Composable
private fun SetupConfirmation(review: SetupReview, model: String, saveKey: Boolean, cancel: () -> Unit, apply: () -> Unit) {
    val fullControl = review.fresh || review.environment == "environment-native" || review.effectiveEnvironment == "environment-native"
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.setup_review_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.setup_review_agent, review.agentName?.let { "$it ($PRIMARY)" } ?: PRIMARY, model))
                review.previousDefault?.takeIf { it != PRIMARY }?.let { Text(stringResource(R.string.setup_review_replaces, it)) }
                if (review.fresh) Text(stringResource(R.string.setup_review_fresh))
                else Text(stringResource(R.string.setup_review_existing, review.environment))
                review.project?.let {
                    Text(stringResource(R.string.setup_review_project, it, review.effectiveAgent, review.effectiveEnvironment))
                }
                if (fullControl) Text(stringResource(R.string.setup_review_access), color = MaterialTheme.colorScheme.error)
                if (saveKey) Text(stringResource(R.string.setup_review_key))
                Text(stringResource(R.string.setup_review_files, review.files.keys.joinToString("\n")))
            }
        },
        confirmButton = {
            TextButton(onClick = apply) {
                Text(stringResource(if (fullControl) R.string.setup_review_allow else R.string.native_setup_save))
            }
        },
        dismissButton = { TextButton(onClick = cancel) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun ModelFields(api: ChatApi, mode: SetupMode, provider: Connection, keys: List<String>,
    onKeySaved: (String) -> Unit, busyState: MutableState<Boolean>, onBusy: (Boolean) -> Unit, onComplete: (String) -> Unit) {
    var busy by busyState
    val scope = rememberCoroutineScope()
    val live = mode == SetupMode.Realtime
    val token = remember { UUID.randomUUID().toString() }
    var selected by remember { mutableStateOf(provider.defaultModel) }
    var custom by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf(provider.baseUrl.orEmpty()) }
    var reference by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var published by remember { mutableStateOf(false) }
    var savedKey by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pair<JSONObject, SetupReview>?>(null) }
    var newRef by remember { mutableStateOf("key-${provider.id}-$token") }
    fun runRequest(action: suspend () -> Unit) {
        if (busy) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            busy = true
            onBusy(true)
            issue = null
            try {
                chatRequest({ issue = it }, action)
            } finally {
                busy = false
                onBusy(false)
            }
        }
    }
    val editable = !busy && !published
    val id = custom.trim().ifEmpty { selected }
    val invalid = id.any(Char::isWhitespace) || (live && !liveId(provider.google, id))
    var ready by remember { mutableStateOf(provider.apiKey) }
    var models by remember { mutableStateOf(provider.models) }
    val account = provider.account
    if (account != null && !published) {
        ProviderAccount(api, account) { ready = it }
        if (account.discovery && ready) {
            TextButton(enabled = editable, onClick = {
                runRequest {
                    val found = JSONArray(api.response("/api/auth/accounts/${Uri.encode(account.id)}/models", null, "POST"))
                    val choices = LinkedHashMap(provider.models)
                    for (index in 0 until found.length()) {
                        val item = found.getJSONObject(index)
                        choices[item.getString("value")] = item.getString("label")
                    }
                    models = choices
                    if (selected !in choices) selected = choices.keys.firstOrNull().orEmpty()
                    if (choices.isEmpty()) issue = ChatIssue(R.string.chat_models_empty)
                }
            }) { Text(stringResource(R.string.account_discover)) }
        }
    }
    if (models.isNotEmpty()) {
        SetupSelect(stringResource(R.string.native_setup_model), models.keys.toList(), selected, editable,
            { models[it] ?: it }) { selected = it; custom = "" }
    }
    OutlinedTextField(custom, { custom = it }, Modifier.fillMaxWidth(), enabled = editable, singleLine = true,
        label = { Text(stringResource(R.string.native_setup_custom_model)) }, isError = invalid)
    if (invalid) Text(stringResource(R.string.invalid_model_id), color = MaterialTheme.colorScheme.error)
    if (provider.baseUrl != null) OutlinedTextField(endpoint, { endpoint = it }, Modifier.fillMaxWidth(),
        enabled = editable, singleLine = true, label = { Text(stringResource(R.string.model_endpoint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
    if (provider.apiKey) {
        val newKey = stringResource(R.string.new_api_key)
        if (keys.isNotEmpty()) SetupSelect(stringResource(R.string.native_setup_api_key), listOf("") + keys, reference,
            editable, { it.ifEmpty { newKey } }) { reference = it; secret = "" }
        if (reference.isEmpty()) OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), enabled = editable,
            label = { Text(stringResource(R.string.native_setup_api_key)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
    }
    var preset by remember(id, endpoint) { mutableStateOf<String?>(null) }
    var presets by remember(id, endpoint) { mutableStateOf(emptyMap<String, String>()) }
    if (!live && editable && id.isNotBlank() && !invalid) {
        if (presets.isEmpty()) {
            TextButton(onClick = {
                runRequest {
                    val query = JSONObject().put("connection", provider.id).put("model_id", id)
                    if (endpoint.isNotBlank()) query.put("base_url", endpoint.trim())
                    val options = api.modelOptions(query).getJSONArray("presets")
                    presets = buildMap {
                        for (index in 0 until options.length()) {
                            val option = options.getJSONObject(index)
                            put(option.getString("value"), option.getString("label"))
                        }
                    }
                }
            }) { Text(stringResource(R.string.account_presets)) }
        } else SetupSelect(stringResource(R.string.account_presets), presets.keys.toList(), preset ?: presets.keys.first(),
            true, { presets.getValue(it) }) { preset = it }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!busy && !published) savedKey?.let { Text(stringResource(R.string.setup_key_saved, it)) }
    issue?.let { ChatIssueText(it) }
    val workspace = mode == SetupMode.Workspace
    val resource = "model-$token"
    val saveKey = provider.apiKey && reference.isEmpty()
    suspend fun finish() {
        if (live && api.mobileModels().none { it.id == resource }) issue = ChatIssue(R.string.live_not_visible)
        else onComplete(if (workspace) PRIMARY else resource)
    }
    suspend fun publish(selection: JSONObject, review: SetupReview? = null) {
        suspend fun unchanged(): Boolean {
            if (review == null) return true
            val status = api.request("/api/setup")
            if (!status.getBoolean("needed")) onComplete(status.getString("default_agent"))
            else if (api.reviewWorkspace(status, selection) == review) return true
            else issue = ChatIssue(R.string.setup_review_changed)
            return false
        }
        if (!unchanged()) return
        if (saveKey) {
            api.updateAuthKey(newRef, secret.trim())
            reference = newRef
            savedKey = newRef
            onKeySaved(newRef)
            newRef = "key-${provider.id}-${UUID.randomUUID()}"
            secret = ""
            // Key storage and setup publication are separate requests, not a transaction.
            if (!unchanged()) return
        }
        val result = api.applySetup(JSONObject().put("selection", selection))
        if (!result.getBoolean("completed")) throw ChatRequestException()
        published = true
        finish()
    }
    pending?.let { (selection, review) ->
        SetupConfirmation(review, "${provider.label} · $id", saveKey, cancel = { pending = null }) {
            pending = null
            runRequest { publish(selection, review) }
        }
    }
    Button(modifier = Modifier.fillMaxWidth(), enabled = !busy && ready && !invalid && id.isNotEmpty() &&
        (!saveKey || secret.isNotBlank()), onClick = {
        runRequest {
            if (published) return@runRequest finish()
            val request = JSONObject().put("connection", provider.id).put("model_id", id)
            preset?.let { request.put("preset", it) }
            if (endpoint.isNotBlank()) request.put("base_url", endpoint.trim())
            if (provider.apiKey) request.put("authentication", JSONObject().put("kind", "api_key")
                .put("credential_ref", reference.ifEmpty { newRef }))
            val recipe = api.prepareModel(request).apply { remove("pricing") }
            val status = api.request("/api/setup")
            if (workspace != status.getBoolean("needed")) {
                if (workspace) onComplete(status.getString("default_agent")) else issue = ChatIssue(R.string.setup_first)
                return@runRequest
            }
            // The profile is required even when configure_workspace=false; then Harness ignores it.
            val fresh = workspace && status.getBoolean("fresh")
            val selection = JSONObject().put("model", recipe).put("environment_profile", "environment-native")
                .put("set_as_default", workspace).put("configure_workspace", fresh)
            if (workspace) {
                selection.put("default_agent", PRIMARY).put("connect_default", true)
                if (fresh) selection.put("include_default_subagents", true)
                else selection.put("enable_live", false).put("enable_dictation", false)
                pending = selection to api.reviewWorkspace(status, selection)
            } else {
                selection.put("new_model_id", resource).put("new_model_name", "${provider.label} · $id")
                api.setupPreview(selection)
                publish(selection)
            }
        }
    }) { Text(stringResource(when {
        published -> R.string.retry
        workspace -> R.string.setup_review_title
        else -> R.string.native_setup_save
    })) }
}
