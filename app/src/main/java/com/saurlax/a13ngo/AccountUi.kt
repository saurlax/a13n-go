package com.saurlax.a13ngo

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
internal fun NativeAccounts(api: ChatApi) {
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
        Text(stringResource(R.string.account_native_keys), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.account_native_warning), style = MaterialTheme.typography.bodySmall)
        if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        actions.issue?.let {
            ChatIssueText(it)
            TextButton(onClick = { actions.version++ }) { Text(stringResource(R.string.chat_reload)) }
        }
        if (keys?.isEmpty() == true && !actions.busy) Text(stringResource(R.string.account_native_no_keys))
        keys.orEmpty().forEach { ref ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Text(ref, Modifier.padding(12.dp))
                Row {
                    TextButton(enabled = !actions.busy, onClick = { editing = ref }) { Text(stringResource(R.string.key_replace)) }
                    TextButton(enabled = !actions.busy, onClick = { deleting = ref }) { Text(stringResource(R.string.account_native_delete)) }
                }
            }
        }
        OutlinedButton(enabled = keys != null && !actions.busy, onClick = { editing = "" }) { Text(stringResource(R.string.new_api_key)) }
        HorizontalDivider()
        Text(stringResource(R.string.account_native_subscriptions), style = MaterialTheme.typography.titleMedium)
        val provider = selected ?: providers.firstOrNull()
        if (provider != null) {
            SetupSelect(stringResource(R.string.native_setup_provider), providers, provider, true, { it.label }) { selected = it }
            key(provider.id) { ProviderAccount(api, provider) }
        }
    }
    editing?.let { original ->
        var ref by remember { mutableStateOf(original) }
        var secret by remember { mutableStateOf("") }
        val duplicate = original.isEmpty() && ref in keys.orEmpty()
        val valid = ref.length <= 128 && ref.matches(Regex("[a-z][a-z0-9]*(?:-[a-z0-9]+)+")) && !duplicate
        AlertDialog(onDismissRequest = { if (!actions.busy) editing = null },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(if (original.isEmpty()) R.string.new_api_key else R.string.key_replace)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(ref, { ref = it }, enabled = original.isEmpty() && !actions.busy, singleLine = true,
                        isError = ref.isNotEmpty() && !valid, label = { Text(stringResource(R.string.account_native_key_reference)) })
                    Text(stringResource(when {
                        duplicate -> R.string.account_key_duplicate
                        original.isEmpty() -> R.string.key_format
                        else -> R.string.key_replace_warning
                    }))
                    OutlinedTextField(secret, { secret = it }, enabled = !actions.busy, singleLine = true,
                        label = { Text(stringResource(R.string.account_native_key_secret)) },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    actions.issue?.let { ChatIssueText(it) }
                }
            }, confirmButton = {
                TextButton(enabled = valid && !actions.busy && secret.isNotBlank(), onClick = {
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
                }) { Text(stringResource(R.string.account_native_save)) }
            }, dismissButton = { TextButton(enabled = !actions.busy, onClick = { editing = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    deleting?.let { ref ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(ref) },
            text = { Text(stringResource(R.string.account_native_delete_warning)) },
            confirmButton = { TextButton(onClick = {
                deleting = null
                scope.launch { actions.run(true) { api.deleteAuthKey(ref) } }
            }) { Text(stringResource(R.string.account_native_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

@Composable
internal fun ProviderAccount(api: ChatApi, provider: AccountProvider, onReady: (Boolean) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val actions = remember(api, provider) { AccountActions() }
    val path = "/api/auth/accounts/${Uri.encode(provider.id)}"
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
            TextButton(onClick = { actions.version++ }) { Text(stringResource(R.string.chat_reload)) }
        }
        Text(stringResource(if (ready) R.string.account_native_ready else R.string.account_native_needs_login))
        if (provider.methods.size > 1) {
            val browser = stringResource(R.string.account_native_open_browser)
            val manual = stringResource(R.string.account_native_callback)
            val device = stringResource(R.string.account_device)
            SetupSelect(stringResource(R.string.account_native_login), provider.methods, method, !actions.busy,
                { when (it) { "device" -> device; "manual_callback" -> manual; else -> browser } }) { method = it }
        }
        rows.forEach { row ->
            val account = "/api/subscriptions/accounts/${Uri.encode(row.id)}"
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(row.name, Modifier.weight(1f))
                        Switch(row.enabled, enabled = !actions.busy, onCheckedChange = { enabled ->
                            scope.launch { actions.run(true) { api.request(account, JSONObject().put("enabled", enabled), "PATCH") } }
                        })
                    }
                    row.usage?.let { Text(stringResource(R.string.account_native_usage, it)) }
                    if (row.usable) {
                        TextButton(enabled = !actions.busy, onClick = {
                            scope.launch { actions.run(true) { api.request("$account/refresh", method = "POST") } }
                        }) { Text(stringResource(R.string.account_native_refresh)) }
                        TextButton(enabled = !actions.busy, onClick = { logout = row.id }) { Text(stringResource(R.string.account_native_logout)) }
                    } else TextButton(enabled = !actions.busy && method.isNotEmpty(), onClick = { start(row.id) }) {
                        Text(stringResource(R.string.account_native_login))
                    }
                }
            }
        }
        sources.forEach { source ->
            TextButton(enabled = !actions.busy && !source.selected, onClick = {
                scope.launch { actions.run(true) {
                    api.request("$path/selection", JSONObject().put("source", source.source).put("account_id", source.accountId), "PUT")
                } }
            }) { Text(source.label + if (source.selected) " · " + stringResource(R.string.account_native_selected) else "") }
        }
        if (ready && !provider.managed) TextButton(enabled = !actions.busy, onClick = { logout = "" }) {
            Text(stringResource(R.string.account_native_logout))
        }
        if (method.isNotEmpty()) OutlinedButton(enabled = !actions.busy, onClick = { start(null) }) {
            Text(stringResource(if (provider.managed) R.string.account_native_sign_in else R.string.account_native_login))
        }
    }
    logout?.let { id ->
        AlertDialog(onDismissRequest = { logout = null }, title = { Text(stringResource(R.string.account_native_logout)) },
            text = { Text(rows.firstOrNull { it.id == id }?.name ?: provider.label) },
            confirmButton = { TextButton(onClick = {
                logout = null
                scope.launch { actions.run(true) {
                    if (id.isEmpty()) api.response(path, null, "DELETE")
                    else api.response("/api/subscriptions/accounts/${Uri.encode(id)}/logout", null, "POST")
                } }
            }) { Text(stringResource(R.string.account_native_logout)) } },
            dismissButton = { TextButton(onClick = { logout = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    login?.let { initial -> LoginDialog(api, initial) { login = null; actions.version++ } }
}

private fun JSONObject.waiting() = optString("state") in listOf("starting", "waiting")

@Composable
private fun LoginDialog(api: ChatApi, initial: JSONObject, close: () -> Unit) {
    val path = "/api/auth/logins/${Uri.encode(initial.optString("session_id"))}"
    val context = LocalContext.current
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
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.account_native_login)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(status.optString("state"))
                if (!status.isNull("message")) Text(status.optString("message"))
                if (waiting && !status.isNull("user_code")) SelectionContainer { Text(stringResource(R.string.account_native_code, status.optString("user_code"))) }
                val url = Uri.parse(status.optString("verification_url"))
                if (waiting && url.scheme == "https" && !url.host.isNullOrBlank() && url.userInfo == null) {
                    Text(url.host.orEmpty())
                    OutlinedButton(onClick = {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE)) }
                        catch (_: ActivityNotFoundException) { actions.issue = ChatIssue(R.string.chat_history_link_unavailable) }
                    }) { Text(stringResource(R.string.account_native_open_browser)) }
                }
                if (waiting && status.optString("method") == "manual_callback") {
                    OutlinedTextField(callback, { callback = it }, label = { Text(stringResource(R.string.account_native_callback)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    TextButton(enabled = callback.isNotBlank() && !actions.busy, onClick = {
                        scope.launch { actions.run { status = api.request("$path/callback", JSONObject().put("callback_url", callback)); callback = "" } }
                    }) { Text(stringResource(R.string.account_native_submit)) }
                }
                actions.issue?.let {
                    ChatIssueText(it)
                    TextButton(onClick = { actions.issue = null; actions.version++ }) { Text(stringResource(R.string.retry)) }
                }
            }
        }, confirmButton = { TextButton(enabled = !actions.busy, onClick = close) { Text(stringResource(R.string.inbox_close)) } },
        dismissButton = { if (waiting) TextButton(enabled = !actions.busy, onClick = {
            scope.launch { actions.run { api.request(path, method = "DELETE"); close() } }
        }) { Text(stringResource(R.string.account_native_cancel)) } })
}
