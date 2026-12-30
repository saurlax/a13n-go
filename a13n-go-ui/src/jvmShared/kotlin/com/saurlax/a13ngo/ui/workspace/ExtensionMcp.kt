package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nTextButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray
import org.json.JSONObject

private data class McpServer(val id: String, val name: String) {
    val tools get() = "/api/mcp/${encodePath(id)}/tools"
    val authorization get() = "/api/mcp-authorization/status/mcp/${encodePath(id)}"
}

private data class ToolPolicy(val digest: String, val tools: Set<String>?, val oauth: Boolean)

private suspend fun WorkspaceApi.authorizeLocal(server: McpServer, open: (String) -> Boolean): Boolean {
    val body = JSONObject().put("kind", "mcp").put("id", server.id)
    // Record both transitions on the IO side: cancellation can drop the result
    // when a completed request switches back to the UI dispatcher.
    var pending: String? = null
    try {
        val (attempt, cookie) = client.extensionPost("/api/mcp-authorization/start", body.toString()) { text, cookie ->
            val result = JSONObject(text)
            if (result.getString("state") == "waiting") pending = result.getString("attempt_id")
            result to cookie
        }
        val id = pending ?: return true
        return handoffMcpLogin(origin, id, cookie, attempt.getString("authorization_url"),
            delivered = { pending = null }, open = { if (!open(it)) throw IOException("Cannot open browser") })
    } catch (_: SecurityException) {
        return false
    } finally {
        pending?.let { id ->
            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    response("/api/mcp-authorization/attempts/${encodePath(id)}", null, "DELETE")
                } catch (error: IOException) {
                    System.err.println("MCP attempt cleanup failed: ${error.javaClass.simpleName}")
                }
            }
        }
    }
}

@Composable
internal fun ExtensionMcp(api: WorkspaceApi, actions: ExtensionActions) {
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
    val openBrowser = rememberBrowser {
        selected?.takeIf { policy?.oauth == true }?.let { server -> actions.run { auth = api.request(server.authorization) } }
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
            if (options.isEmpty()) item { ExtensionNote(stringResource(Res.string.ext_no_mcp)) }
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
            val disconnect = stringResource(Res.string.ext_disconnect)
            val message = stringResource(Res.string.ext_disconnect_message, server.name)
            ExtensionTitle(stringResource(Res.string.ext_authorization))
            if (state != null) Text(stringResource(when (state) {
                "connected" -> Res.string.ext_connected
                "disconnected" -> Res.string.ext_disconnected
                else -> Res.string.ext_reconnect
            }))
            if (scopes.isNotEmpty()) ExtensionNote(scopes.joinToString(", "))
            if (phase == "connecting" || phase == "waiting") ExtensionNote(stringResource(Res.string.ext_pending))
            if (phase == "failed") Text(login.extensionText("error"), color = MaterialTheme.colorScheme.error)
            val authorize = stringResource(Res.string.ext_browser)
            val consent = stringResource(Res.string.mcp_local_consent, server.name)
            ExtensionNote(stringResource(if (local) Res.string.mcp_local_help else Res.string.ext_browser_help, server.name), Modifier.padding(top = 8.dp))
            if (browserFailed) Text(stringResource(Res.string.ext_browser_error), color = MaterialTheme.colorScheme.error)
            A13nTextButton({
                browserFailed = false
                if (local) {
                    actions.confirmation = ExtensionConfirmation(authorize, consent) {
                        browserFailed = !api.authorizeLocal(server, openBrowser)
                        auth = api.request(server.authorization)
                    }
                } else {
                    // Remote workspaces set the callback cookie directly in their own browser session.
                    val uri = java.net.URI(api.origin)
                    browserFailed = uri.scheme != "https" || uri.userInfo != null || uri.host.isNullOrBlank() ||
                        !openBrowser(api.origin + "/settings/connections?tab=mcp")
                }
            }, enabled = !actions.busy) { Text(authorize) }
            if (state != null && state != "disconnected") A13nTextButton({
                actions.confirmation = ExtensionConfirmation(disconnect, message) {
                    api.response("/api/mcp-authorization/disconnect", JSONObject().put("kind", "mcp").put("id", server.id), "POST")
                    auth = api.request(server.authorization)
                    discovered = null
                }
            }, enabled = !actions.busy) { Text(disconnect, color = MaterialTheme.colorScheme.error) }
            HorizontalDivider()
        }
        item {
            val test = stringResource(Res.string.ext_test)
            val warning = stringResource(Res.string.ext_test_warning, server.name)
            A13nButton({
                actions.confirmation = ExtensionConfirmation(test, warning) {
                    discovered = null
                    saved = false
                    discovered = JSONArray(api.extensionPost("${server.tools}/discover", JSONObject())).objects()
                        .associateBy { it.getString("name") }
                }
            }, Modifier.fillMaxWidth(), enabled = !actions.busy, outlined = true) { Text(test) }
            if (tools != null) ExtensionNote(stringResource(Res.string.ext_discovered, tools.size), Modifier.padding(top = 6.dp))
        }
        item {
            ExtensionTitle(stringResource(Res.string.ext_tool_access))
            ExtensionToggle(stringResource(Res.string.ext_all_tools), draft == null, !actions.busy) { checked ->
                selection = if (checked) null else names.toSet()
                saved = false
            }
            ExtensionNote(stringResource(if (draft == null) Res.string.ext_dynamic else Res.string.ext_explicit))
            if (draft != null && draft.size > 1024) Text(stringResource(Res.string.ext_limit), color = MaterialTheme.colorScheme.error)
            if (draft != current.tools) {
                val save = stringResource(Res.string.ext_save)
                val summary = if (draft == null) stringResource(Res.string.ext_all_tools) else stringResource(Res.string.ext_selected, draft.size)
                A13nButton({
                    actions.confirmation = ExtensionConfirmation(save, "${server.name}\n$summary") {
                        val body = JSONObject().put("resource_digest", current.digest)
                            .put("tools", if (draft == null) JSONObject.NULL else JSONArray(draft.toList()))
                        api.request(server.tools, body, "PUT")
                        load(server)
                        saved = true
                    }
                }, Modifier.fillMaxWidth(), enabled = !actions.busy && draft.orEmpty().size <= 1024) { Text(save) }
            }
            if (saved) Text(stringResource(Res.string.ext_saved), color = MaterialTheme.colorScheme.primary)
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
                A13nTextButton({ detail = descriptor }) { Text(stringResource(Res.string.ext_schema)) }
            } else if (tools != null) {
                ExtensionNote(stringResource(if (name in current.tools.orEmpty()) Res.string.ext_not_found else Res.string.mcp_draft_missing))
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
            }, confirmButton = { A13nTextButton({ detail = null }) { Text(stringResource(Res.string.action_ok)) } })
    }
}

@Composable
internal fun ExtensionToggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = change).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
