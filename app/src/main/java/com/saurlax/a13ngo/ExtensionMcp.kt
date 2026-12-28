package com.saurlax.a13ngo

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class McpServer(val id: String, val name: String) {
    val tools get() = "/api/mcp/${Uri.encode(id)}/tools"
    val authorization get() = "/api/mcp-authorization/status/mcp/${Uri.encode(id)}"
}

private data class ToolPolicy(val digest: String, val tools: Set<String>?, val oauth: Boolean)

private suspend fun ChatApi.authorizeLocal(server: McpServer, open: (Uri) -> Unit): Boolean {
    val body = JSONObject().put("kind", "mcp").put("id", server.id)
    // Record both transitions on the IO side: cancellation can drop the result
    // when a completed request switches back to the UI dispatcher.
    var pending: String? = null
    try {
        val (attempt, cookie) = extensionPost("/api/mcp-authorization/start", body) { request ->
            val result = JSONObject(request.inputStream.bufferedReader().use { it.readText() })
            if (result.getString("state") == "waiting") pending = result.getString("attempt_id")
            result to request.getHeaderField("Set-Cookie").orEmpty()
        }
        val id = pending ?: return true
        return handoffMcpLogin(origin, id, cookie, attempt.getString("authorization_url"),
            delivered = { pending = null }, open = { open(Uri.parse(it)) })
    } catch (_: ActivityNotFoundException) {
        return false
    } catch (_: SecurityException) {
        return false
    } finally {
        pending?.let { id ->
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    connection("/api/mcp-authorization/attempts/${Uri.encode(id)}", "DELETE", "application/json",
                        write = { it.connectTimeout = 2000; it.readTimeout = 2000 }) { Unit }
                } catch (error: IOException) {
                    android.util.Log.w("McpLogin", "Attempt cleanup failed: ${error.javaClass.simpleName}")
                }
            }
        }
    }
}

@Composable
internal fun ExtensionMcp(api: ChatApi, actions: ExtensionActions) {
    var servers by remember { mutableStateOf<List<McpServer>?>(null) }
    var selected by remember { mutableStateOf<McpServer?>(null) }
    var policy by remember { mutableStateOf<ToolPolicy?>(null) }
    var auth by remember { mutableStateOf<JSONObject?>(null) }
    var discovered by remember { mutableStateOf<Map<String, JSONObject>?>(null) }
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var detail by remember { mutableStateOf<JSONObject?>(null) }
    var browserFailed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    suspend fun load(server: McpServer) {
        selected = server
        auth = null
        browserFailed = false
        saved = false
        policy = null
        selection = null
        discovered = null
        val data = api.request(server.tools)
        val current = ToolPolicy(data.getString("resource_digest"), data.optJSONArray("tools")?.strings()?.toSet(), data.getBoolean("oauth"))
        policy = current
        selection = current.tools
        if (current.oauth) auth = api.request(server.authorization)
    }
    LaunchedEffect(actions.revision) {
        actions.run {
            val options = api.request("/api/selectors").getJSONArray("mcp_servers").objects().map {
                McpServer(it.getString("resource_id"), it.getString("name"))
            }
            servers = options
            val server = options.find { it.id == selected?.id } ?: options.firstOrNull()
            if (server != null) load(server) else selected = null
        }
    }
    val browser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        selected?.takeIf { policy?.oauth == true }?.let { server -> actions.run { auth = api.request(server.authorization) } }
    }
    fun openBrowser(uri: Uri) {
        browser.launch(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
    }
    val local = api.origin.startsWith("http://127.0.0.1:")
    val options = servers ?: return
    val server = selected
    val current = policy
    // Browser return can precede the provider's token exchange. Refresh only the
    // account, not the policy and its unsaved grant edits.
    LaunchedEffect(server, auth, actions.busy) {
        val phase = auth?.optJSONObject("login")?.optString("state")
        if (server != null && !actions.busy && (phase == "waiting" || phase == "connecting")) {
            delay(2500)
            chatRequest({ actions.issue = it }) { auth = api.request(server.authorization) }
        }
    }
    val tools = discovered
    val draft = selection
    val names = remember(tools, current, draft) {
        buildSet {
            addAll(tools.orEmpty().keys)
            addAll(current?.tools.orEmpty())
            addAll(draft.orEmpty())
        }.toList()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (server == null) {
            if (options.isEmpty()) item { ExtensionNote(stringResource(R.string.ext_no_mcp)) }
            return@LazyColumn
        }
        item {
            ExtensionChoice(server.name, options.map { "${it.name} · ${it.id}" }, !actions.busy) { actions.run { load(options[it]) } }
            ExtensionNote(server.id, Modifier.padding(top = 8.dp))
        }
        if (current == null) return@LazyColumn
        if (current.oauth) item {
            val status = auth
            val state = status?.getString("state")
            val login = status?.optJSONObject("login")
            val phase = login?.getString("state")
            val scopes = status?.optJSONArray("scopes")?.strings().orEmpty()
            val disconnect = stringResource(R.string.ext_disconnect)
            val message = stringResource(R.string.ext_disconnect_message, server.name)
            ExtensionTitle(stringResource(R.string.ext_authorization))
            if (state != null) Text(stringResource(when (state) {
                "connected" -> R.string.ext_connected
                "disconnected" -> R.string.ext_disconnected
                else -> R.string.ext_reconnect
            }))
            if (scopes.isNotEmpty()) ExtensionNote(scopes.joinToString(", "))
            if (phase == "connecting" || phase == "waiting") ExtensionNote(stringResource(R.string.ext_pending))
            if (phase == "failed") Text(login.extensionText("error"), color = MaterialTheme.colorScheme.error)
            val authorize = stringResource(R.string.ext_browser)
            val consent = stringResource(R.string.mcp_local_consent, server.name)
            ExtensionNote(stringResource(if (local) R.string.mcp_local_help else R.string.ext_browser_help, server.name), Modifier.padding(top = 8.dp))
            if (browserFailed) Text(stringResource(R.string.ext_browser_error), color = MaterialTheme.colorScheme.error)
            TextButton({
                browserFailed = false
                if (local) {
                    actions.confirmation = ExtensionConfirmation(authorize, consent) {
                        browserFailed = !api.authorizeLocal(server, ::openBrowser)
                        auth = api.request(server.authorization)
                    }
                } else {
                    // Remote workspaces set the callback cookie directly in their own browser session.
                    val uri = Uri.parse(api.origin).buildUpon().path("/settings/connections").appendQueryParameter("tab", "mcp").build()
                    if (uri.scheme != "https" || uri.userInfo != null || uri.host.isNullOrBlank()) browserFailed = true
                    else try {
                        openBrowser(uri)
                    } catch (_: ActivityNotFoundException) {
                        browserFailed = true
                    } catch (_: SecurityException) {
                        browserFailed = true
                    }
                }
            }, enabled = !actions.busy) { Text(authorize) }
            if (state != null && state != "disconnected") TextButton({
                actions.confirmation = ExtensionConfirmation(disconnect, message) {
                    api.response("/api/mcp-authorization/disconnect", JSONObject().put("kind", "mcp").put("id", server.id), "POST")
                    auth = api.request(server.authorization)
                    discovered = null
                }
            }, enabled = !actions.busy) { Text(disconnect, color = MaterialTheme.colorScheme.error) }
            HorizontalDivider()
        }
        item {
            val test = stringResource(R.string.ext_test)
            val warning = stringResource(R.string.ext_test_warning, server.name)
            OutlinedButton({
                actions.confirmation = ExtensionConfirmation(test, warning) {
                    discovered = null
                    saved = false
                    discovered = JSONArray(api.extensionPost("${server.tools}/discover", JSONObject())).objects()
                        .associateBy { it.getString("name") }
                }
            }, Modifier.fillMaxWidth(), enabled = !actions.busy) { Text(test) }
            if (tools != null) ExtensionNote(stringResource(R.string.ext_discovered, tools.size), Modifier.padding(top = 6.dp))
        }
        item {
            ExtensionTitle(stringResource(R.string.ext_tool_access))
            ExtensionToggle(stringResource(R.string.ext_all_tools), draft == null, !actions.busy) { checked ->
                selection = if (checked) null else names.toSet()
                saved = false
            }
            ExtensionNote(stringResource(if (draft == null) R.string.ext_dynamic else R.string.ext_explicit))
            if (draft != null && draft.size > 1024) Text(stringResource(R.string.ext_limit), color = MaterialTheme.colorScheme.error)
            if (draft != current.tools) {
                val save = stringResource(R.string.ext_save)
                val summary = if (draft == null) stringResource(R.string.ext_all_tools) else stringResource(R.string.ext_selected, draft.size)
                Button({
                    actions.confirmation = ExtensionConfirmation(save, "${server.name}\n$summary") {
                        val body = JSONObject().put("resource_digest", current.digest)
                            .put("tools", if (draft == null) JSONObject.NULL else JSONArray(draft.toList()))
                        api.request(server.tools, body, "PUT")
                        load(server)
                        saved = true
                    }
                }, Modifier.fillMaxWidth(), enabled = !actions.busy && draft.orEmpty().size <= 1024) { Text(save) }
            }
            if (saved) Text(stringResource(R.string.ext_saved), color = MaterialTheme.colorScheme.primary)
        }
        items(names, key = { it }) { name ->
            val descriptor = tools?.get(name)
            HorizontalDivider()
            ExtensionToggle(name, draft == null || name in draft, !actions.busy && draft != null) { checked ->
                selection = if (checked) draft.orEmpty() + name else draft.orEmpty() - name
                saved = false
            }
            if (descriptor != null) {
                Text(descriptor.getString("description"), style = MaterialTheme.typography.bodySmall,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton({ detail = descriptor }) { Text(stringResource(R.string.ext_schema)) }
            } else if (tools != null) {
                ExtensionNote(stringResource(if (name in current.tools.orEmpty()) R.string.ext_not_found else R.string.mcp_draft_missing))
            }
        }
    }
    detail?.let { tool ->
        AlertDialog(onDismissRequest = { detail = null }, title = { Text(tool.getString("name"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tool.getString("description"))
                    ExtensionNote(remember(tool) { tool.getJSONObject("input_schema").toString(2) })
                }
            }, confirmButton = { TextButton({ detail = null }) { Text(stringResource(android.R.string.ok)) } })
    }
}

@Composable
internal fun ExtensionToggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = change).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
