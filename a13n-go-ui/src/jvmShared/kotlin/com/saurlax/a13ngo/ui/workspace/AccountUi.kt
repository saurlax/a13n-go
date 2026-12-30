package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nSelect
import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nSwitch
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray
import org.json.JSONObject

private class AccountActions {
    var busy by mutableStateOf(false)
    var issue by mutableStateOf<ChatIssue?>(null)
    var version by mutableIntStateOf(0)
    suspend fun run(refresh: Boolean = false, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        issue = null
        try {
            chatRequest({ issue = it }) {
                action()
                if (refresh) version++
            }
        } finally { busy = false }
    }
}

@Composable
internal fun NativeAccounts(api: WorkspaceApi) {
    val scope = rememberCoroutineScope()
    val actions = remember(api) { AccountActions() }
    var keys by remember(api) { mutableStateOf<List<String>?>(null) }
    suspend fun reloadKeys(): List<String> {
        keys = null
        val list = api.authKeys()
        return List(list.length()) { list.getJSONObject(it).getString("credential_ref") }.also { keys = it }
    }
    var providers by remember { mutableStateOf(emptyList<AccountProvider>()) }
    var selected by remember { mutableStateOf<AccountProvider?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(api, actions.version) {
        actions.run {
            reloadKeys()
            val entries = api.modelChoices().getJSONArray("connections")
            providers = (0 until entries.length()).mapNotNull { entries.getJSONObject(it).accountProvider() }.distinctBy { it.id }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.account_native_keys), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(Res.string.account_native_warning), style = MaterialTheme.typography.bodySmall)
        if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        actions.issue?.let {
            ChatIssueText(it)
            A13nTextButton(onClick = { actions.version++ }) { Text(stringResource(Res.string.chat_reload)) }
        }
        if (keys?.isEmpty() == true && !actions.busy) Text(stringResource(Res.string.account_native_no_keys))
        keys.orEmpty().forEach { ref ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Text(ref, Modifier.padding(12.dp))
                Row {
                    A13nTextButton(enabled = !actions.busy, onClick = { editing = ref }) { Text(stringResource(Res.string.key_replace)) }
                    A13nTextButton(enabled = !actions.busy, onClick = { deleting = ref }) { Text(stringResource(Res.string.account_native_delete)) }
                }
            }
        }
        A13nButton(outlined = true, enabled = keys != null && !actions.busy, onClick = { editing = "" }) { Text(stringResource(Res.string.new_api_key)) }
        HorizontalDivider()
        Text(stringResource(Res.string.account_native_subscriptions), style = MaterialTheme.typography.titleMedium)
        val provider = selected ?: providers.firstOrNull()
        if (provider != null) {
            A13nSelect(stringResource(Res.string.native_setup_provider), providers, provider, true, { it.label }) { selected = it }
            key(provider.id) { ProviderAccount(api, provider) }
        }
    }
    editing?.let { original ->
        var ref by remember { mutableStateOf(original) }
        var secret by remember { mutableStateOf("") }
        val duplicate = original.isEmpty() && ref in keys.orEmpty()
        val valid = ref.length <= 128 && ref.matches(Regex("[a-z][a-z0-9]*(?:-[a-z0-9]+)+")) && !duplicate
        AlertDialog(onDismissRequest = { if (!actions.busy) editing = null },
            properties = secureDialogProperties(true),
            title = { Text(stringResource(if (original.isEmpty()) Res.string.new_api_key else Res.string.key_replace)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    A13nTextField(ref, { ref = it }, Modifier.fillMaxWidth(), enabled = original.isEmpty() && !actions.busy, singleLine = true,
                        isError = ref.isNotEmpty() && !valid, label = { Text(stringResource(Res.string.account_native_key_reference)) })
                    Text(stringResource(when {
                        duplicate -> Res.string.account_key_duplicate
                        original.isEmpty() -> Res.string.key_format
                        else -> Res.string.key_replace_warning
                    }))
                    A13nTextField(secret, { secret = it }, Modifier.fillMaxWidth(), enabled = !actions.busy, singleLine = true,
                        label = { Text(stringResource(Res.string.account_native_key_secret)) },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    actions.issue?.let { ChatIssueText(it) }
                }
            }, confirmButton = {
                A13nTextButton(enabled = valid && !actions.busy && secret.isNotBlank(), onClick = {
                    val reference = ref
                    scope.launch {
                        actions.run {
                            // PUT is an upsert. A concurrent writer can still win between GET and PUT.
                            if (original.isEmpty() && reference in reloadKeys()) return@run
                            api.updateAuthKey(reference, secret.trim())
                            editing = null
                            actions.version++
                        }
                    }
                }) { Text(stringResource(Res.string.account_native_save)) }
            }, dismissButton = { A13nTextButton(enabled = !actions.busy, onClick = { editing = null }) { Text(stringResource(Res.string.action_cancel)) } })
    }
    deleting?.let { ref ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(ref) },
            text = { Text(stringResource(Res.string.account_native_delete_warning)) },
            confirmButton = { A13nTextButton(onClick = {
                deleting = null
                scope.launch { actions.run(true) { api.deleteAuthKey(ref) } }
            }) { Text(stringResource(Res.string.account_native_delete)) } },
            dismissButton = { A13nTextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.action_cancel)) } })
    }
}

@Composable
internal fun ProviderAccount(api: WorkspaceApi, provider: AccountProvider, onReady: (Boolean) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val actions = remember(api, provider) { AccountActions() }
    val path = "/api/auth/accounts/${encodePath(provider.id)}"
    var rows by remember { mutableStateOf(emptyList<SubscriptionAccountRow>()) }
    var sources by remember { mutableStateOf(emptyList<AccountSource>()) }
    var ready by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf<JSONObject?>(null) }
    var logout by remember { mutableStateOf<String?>(null) }
    var method by remember { mutableStateOf(provider.methods.firstOrNull().orEmpty()) }
    LaunchedEffect(actions.version) {
        actions.run {
            if (provider.managed) {
                rows = api.request("/api/subscriptions").subscriptionRows().filter { it.provider == provider.id }
                ready = rows.any { it.enabled && it.usable }
            } else ready = api.request(path).getBoolean("usable")
            onReady(ready)
            if (provider.sources) sources = JSONArray(api.response("$path/sources", null, "GET")).accountSources()
            val current = api.response("/api/auth/logins", null, "GET")
            if (current != "null") {
                val status = JSONObject(current)
                if (status.optString("provider") == provider.id && status.waiting()) login = status
            }
        }
    }
    fun start(id: String?) {
        scope.launch {
            actions.run {
                val body = JSONObject().put("provider", provider.id).put("method", method)
                if (provider.managed) {
                    val account = id ?: api.request("/api/subscriptions/accounts", JSONObject()
                        .put("provider", provider.id).put("name", provider.label)).getString("id")
                    body.put("account_id", account)
                    if (id == null) actions.version++
                }
                login = api.request("/api/auth/logins", body)
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        actions.issue?.let {
            ChatIssueText(it)
            A13nTextButton(onClick = { actions.version++ }) { Text(stringResource(Res.string.chat_reload)) }
        }
        Text(stringResource(if (ready) Res.string.account_native_ready else Res.string.account_native_needs_login))
        if (provider.methods.size > 1) {
            val browser = stringResource(Res.string.account_native_open_browser)
            val manual = stringResource(Res.string.account_native_callback)
            val device = stringResource(Res.string.account_device)
            A13nSelect(stringResource(Res.string.account_native_login), provider.methods, method, !actions.busy,
                { when (it) { "device" -> device; "manual_callback" -> manual; else -> browser } }) { method = it }
        }
        rows.forEach { row ->
            val account = "/api/subscriptions/accounts/${encodePath(row.id)}"
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(row.name, Modifier.weight(1f))
                        A13nSwitch(row.enabled, enabled = !actions.busy, onCheckedChange = { enabled ->
                            scope.launch { actions.run(true) { api.request(account, JSONObject().put("enabled", enabled), "PATCH") } }
                        })
                    }
                    row.usage?.let { Text(stringResource(Res.string.account_native_usage, it)) }
                    if (row.usable) {
                        A13nTextButton(enabled = !actions.busy, onClick = {
                            scope.launch { actions.run(true) { api.request("$account/refresh", method = "POST") } }
                        }) { Text(stringResource(Res.string.account_native_refresh)) }
                        A13nTextButton(enabled = !actions.busy, onClick = { logout = row.id }) { Text(stringResource(Res.string.account_native_logout)) }
                    } else A13nTextButton(enabled = !actions.busy && method.isNotEmpty(), onClick = { start(row.id) }) {
                        Text(stringResource(Res.string.account_native_login))
                    }
                }
            }
        }
        sources.forEach { source ->
            A13nTextButton(enabled = !actions.busy && !source.selected, onClick = {
                scope.launch { actions.run(true) {
                    api.request("$path/selection", JSONObject().put("source", source.source).put("account_id", source.accountId), "PUT")
                } }
            }) { Text(source.label + if (source.selected) " · " + stringResource(Res.string.account_native_selected) else "") }
        }
        if (ready && !provider.managed) A13nTextButton(enabled = !actions.busy, onClick = { logout = "" }) {
            Text(stringResource(Res.string.account_native_logout))
        }
        if (method.isNotEmpty()) A13nButton(outlined = true, enabled = !actions.busy, onClick = { start(null) }) {
            Text(stringResource(if (provider.managed) Res.string.account_native_sign_in else Res.string.account_native_login))
        }
    }
    logout?.let { id ->
        AlertDialog(onDismissRequest = { logout = null }, title = { Text(stringResource(Res.string.account_native_logout)) },
            text = { Text(rows.firstOrNull { it.id == id }?.name ?: provider.label) },
            confirmButton = { A13nTextButton(onClick = {
                logout = null
                scope.launch { actions.run(true) {
                    if (id.isEmpty()) api.response(path, null, "DELETE")
                    else api.response("/api/subscriptions/accounts/${encodePath(id)}/logout", null, "POST")
                } }
            }) { Text(stringResource(Res.string.account_native_logout)) } },
            dismissButton = { A13nTextButton(onClick = { logout = null }) { Text(stringResource(Res.string.action_cancel)) } })
    }
    login?.let { initial -> LoginDialog(api, initial) { login = null; actions.version++ } }
}

private fun JSONObject.waiting() = optString("state") in listOf("starting", "waiting")

@Composable
private fun LoginDialog(api: WorkspaceApi, initial: JSONObject, close: () -> Unit) {
    val browser = rememberBrowser()
    val path = "/api/auth/logins/${encodePath(initial.optString("session_id"))}"
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(initial) }
    var callback by remember { mutableStateOf("") }
    val actions = remember { AccountActions() }
    val waiting = status.waiting()
    LaunchedEffect(waiting, actions.version, actions.busy) {
        if (!waiting || actions.busy) return@LaunchedEffect
        while (actions.issue == null) {
            delay(2000)
            chatRequest({ actions.issue = it }) { status = api.request(path) }
            if (!status.waiting()) break
        }
    }
    AlertDialog(onDismissRequest = { if (!actions.busy) close() },
        properties = secureDialogProperties(true),
        title = { Text(stringResource(Res.string.account_native_login)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(status.optString("state"))
                if (!status.isNull("message")) Text(status.optString("message"))
                if (waiting && !status.isNull("user_code")) SelectionContainer { Text(stringResource(Res.string.account_native_code, status.optString("user_code"))) }
                val url = status.optString("verification_url").toHttpUrlOrNull()
                if (waiting && url != null && url.isHttps && url.username.isEmpty() && url.password.isEmpty()) {
                    Text(url.host.orEmpty())
                    A13nButton(onClick = {
                        if (!browser(url.toString())) { actions.issue = ChatIssue(Res.string.chat_history_link_unavailable) }
                    }, outlined = true) { Text(stringResource(Res.string.account_native_open_browser)) }
                }
                if (waiting && status.optString("method") == "manual_callback") {
                    A13nTextField(callback, { callback = it }, label = { Text(stringResource(Res.string.account_native_callback)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    A13nTextButton(enabled = callback.isNotBlank() && !actions.busy, onClick = {
                        scope.launch { actions.run { status = api.request("$path/callback", JSONObject().put("callback_url", callback)); callback = "" } }
                    }) { Text(stringResource(Res.string.account_native_submit)) }
                }
                actions.issue?.let {
                    ChatIssueText(it)
                    A13nTextButton(onClick = { actions.issue = null; actions.version++ }) { Text(stringResource(Res.string.retry)) }
                }
            }
        }, confirmButton = { A13nTextButton(enabled = !actions.busy, onClick = close) { Text(stringResource(Res.string.inbox_close)) } },
        dismissButton = { if (waiting) A13nTextButton(enabled = !actions.busy, onClick = {
            scope.launch { actions.run { api.request(path, method = "DELETE"); close() } }
        }) { Text(stringResource(Res.string.account_native_cancel)) } })
}
