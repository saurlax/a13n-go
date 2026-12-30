package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nDropdownMenu
import com.saurlax.a13ngo.ui.components.A13nDropdownMenuItem
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import com.saurlax.a13ngo.ui.WorkspaceThread
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONObject

@Composable
internal fun ConfigResources(api: WorkspaceApi, kind: String, addModel: () -> Unit, onThread: (WorkspaceThread) -> Unit) {
    key(api, kind) { ResourcePage(api, kind, addModel, onThread) }
}

private suspend fun resourceRequest(error: (ChatIssue) -> Unit, block: suspend () -> Unit) {
    try {
        chatRequest(error, block)
    } catch (failure: ResourceFailure) {
        error(ChatIssue(failure.label))
    } catch (_: IllegalArgumentException) {
        error(ChatIssue(Res.string.cr_invalid))
    }
}

@Composable
private fun ResourcePage(api: WorkspaceApi, kind: String, addModel: () -> Unit, onThread: (WorkspaceThread) -> Unit) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var sources by remember { mutableStateOf<List<ResourceSource>>(emptyList()) }
    var labels by remember { mutableStateOf<Map<String, ResourceLabel>>(emptyMap()) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<ChatIssue?>(null) }
    var editor by remember { mutableStateOf<ResourceDraft?>(null) }
    var deleting by remember { mutableStateOf<ResourceSource?>(null) }
    var search by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<StringResource?>(null) }
    val copyName = stringResource(Res.string.cr_copy_name)
    val workspace = kind == "workspace"
    val resourceKind = when (kind) {
        "environment" -> "environment_profile"
        "workspace" -> "root"
        else -> kind
    }
    val entries = remember(sources, search, labels) {
        sources.filter { row ->
            (workspace || row.id.isNotEmpty()) && (row.kind == resourceKind || kind == "agent" && row.kind == "acp_agent") &&
                (row.id.contains(search, true) || row.path.contains(search, true) ||
                    labels[row.id]?.let { it.name.contains(search, true) || it.detail.contains(search, true) } == true)
        }
    }
    val builtIns = remember(labels, sources, search) {
        if (kind != "environment") emptyMap() else labels.filter { (id, label) ->
            id.startsWith("environment-") && sources.none { it.id == id } &&
                (label.name.contains(search, true) || id.contains(search, true) || label.detail.contains(search, true))
        }
    }
    LaunchedEffect(refresh) {
        busy = true
        error = null
        resourceRequest({ error = it }) {
            sources = api.resourceSources()
            labels = api.resourceLabels()
        }
        busy = false
    }
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = null
        error = null
        scope.launch {
            resourceRequest({ error = it }, block)
            busy = false
        }
    }
    fun open(row: ResourceSource, copy: Boolean = false, tools: Boolean = false) = run {
        editor = api.openResource(row, copy, tools, copyName)
    }
    fun start(row: ResourceSource) = run {
        val key = if (row.kind == "project") "project_id" else "agent_id"
        val result = api.request("/api/threads", JSONObject().put("defaults", JSONObject().put(key, row.id)))
        onThread(result.thread())
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        if (!workspace) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                A13nTextField(search, { search = it }, Modifier.weight(1f),
                    hint = stringResource(Res.string.cr_search))
                A13nButton({ if (kind == "model") addModel() else editor = newResource(resourceKind) }, enabled = !busy) { Text(stringResource(Res.string.cr_add)) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (workspace) stringResource(Res.string.cr_defaults) else stringResource(Res.string.cr_count, entries.size),
                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (kind == "agent") A13nTextButton({ editor = newResource("acp_agent") }, enabled = !busy) { Text(stringResource(Res.string.cr_add_acp)) }
            A13nTextButton({ refresh++ }, enabled = !busy) { Text(stringResource(Res.string.cr_reload)) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { ChatIssueText(it, Modifier.padding(vertical = 8.dp)) }
        notice?.let { Text(stringResource(it), Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary) }
        if (entries.isEmpty() && builtIns.isEmpty() && !busy && error == null) {
            ResourceHint(if (search.isEmpty()) Res.string.cr_empty else Res.string.cr_no_matches)
        }
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(entries, key = { it.path + ":" + it.id }) { row ->
                val label = labels[row.id]
                var menu by remember { mutableStateOf(false) }
                OutlinedCard(onClick = { open(row) }, enabled = !busy && row.writable, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (workspace) stringResource(Res.string.cr_workspace) else label?.name ?: row.id,
                            style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (label == null) row.path else row.id, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        if (!label?.detail.isNullOrBlank() && row.kind != "mcp_server") {
                            Text(label!!.detail, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (row.kind == "acp_agent") ResourceHint(Res.string.cr_acp)
                        if (row.siblings > 1) ResourceHint(Res.string.cr_shared_source)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            A13nTextButton({ open(row) }, enabled = !busy && row.writable) { Text(stringResource(Res.string.cr_edit)) }
                            if (kind == "project" || kind == "agent") A13nTextButton({ start(row) }, enabled = !busy) { Text(stringResource(Res.string.cr_chat)) }
                            if (row.kind == "mcp_server") A13nTextButton({ open(row, tools = true) }, enabled = !busy && row.writable) { Text(stringResource(Res.string.cr_tools)) }
                            Spacer(Modifier.weight(1f))
                            if (!workspace) Box {
                                A13nTextButton({ menu = true }, enabled = !busy) { Text(stringResource(Res.string.cr_more)) }
                                A13nDropdownMenu(menu, { menu = false }) {
                                    A13nDropdownMenuItem({ Text(stringResource(Res.string.cr_duplicate)) }, { menu = false; open(row, copy = true) })
                                    A13nDropdownMenuItem({ Text(stringResource(Res.string.cr_delete), color = MaterialTheme.colorScheme.error) },
                                        { menu = false; deleting = row }, enabled = row.writable && row.siblings == 1)
                                }
                            }
                        }
                    }
                }
            }
            if (kind == "environment") {
                builtIns.forEach { (id, label) ->
                    item(key = id) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(label.name, style = MaterialTheme.typography.titleMedium)
                            ResourceHint(Res.string.cr_builtin)
                            Text(label.detail, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
    deleting?.let { row ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(Res.string.cr_delete)) },
            text = { Text(stringResource(Res.string.cr_delete_hint, row.id, row.path)) }, confirmButton = {
                A13nTextButton({
                    deleting = null
                    run {
                        api.ensureCurrent(row, row.path, row.id)
                        api.request(row.endpoint, null, "DELETE")
                        notice = Res.string.cr_deleted
                        refresh++
                    }
                }) { Text(stringResource(Res.string.cr_delete), color = MaterialTheme.colorScheme.error) }
            }, dismissButton = { A13nTextButton({ deleting = null }) { Text(stringResource(Res.string.action_cancel)) } })
    }
    editor?.let { draft ->
        ResourceEditor(api, draft, sources, labels, { editor = null }) {
            editor = null
            search = ""
            notice = Res.string.cr_saved
            refresh++
        }
    }
}

@Composable
private fun ResourceEditor(api: WorkspaceApi, draft: ResourceDraft, sources: List<ResourceSource>, labels: Map<String, ResourceLabel>, close: () -> Unit, saved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<ChatIssue?>(null) }
    var busy by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<ResourceReview?>(null) }
    val advanced = draft.raw != null
    fun dismiss() {
        if (!busy) {
            if (draft.dirty) discard = true else close()
        }
    }
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            resourceRequest({ error = it }, block)
            busy = false
        }
    }
    Dialog(onDismissRequest = ::dismiss, properties = secureDialogProperties(false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    A13nTextButton(::dismiss, enabled = !busy) { Text(stringResource(Res.string.action_cancel)) }
                    Spacer(Modifier.weight(1f))
                    A13nTextButton({
                        run {
                            if (advanced) {
                                val parsed = parseConfig(draft.raw.orEmpty())
                                if (draft.kind != "root" && draft.toolDigest == null &&
                                    (parsed["kind"] != draft.kind || (draft.source != null && draft.source.id != parsed["id"]))) {
                                    throw ResourceFailure(Res.string.cr_bad_id)
                                }
                                draft.data = parsed
                                draft.text = draft.raw
                                draft.raw = null
                            } else {
                                if (draft.invalid.isNotEmpty()) throw ResourceFailure(Res.string.cr_invalid)
                                draft.raw = draft.text ?: dumpConfig(draft.data)
                            }
                        }
                    }, enabled = !busy) { Text(stringResource(if (advanced) Res.string.cr_form else Res.string.cr_yaml)) }
                    A13nButton({ run { preview = api.reviewResource(draft) } }, enabled = !busy && (draft.dirty || draft.source == null)) {
                        Text(stringResource(Res.string.cr_review))
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { ChatIssueText(it, Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) }
                HorizontalDivider()
                key(advanced) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(draft.source?.path ?: stringResource(Res.string.cr_new, draft.kind), style = MaterialTheme.typography.titleMedium)
                        if (advanced) {
                            ResourceHint(if (draft.connection) Res.string.cr_keep_saved else Res.string.cr_advanced_hint)
                            A13nTextField(draft.raw.orEmpty(), { draft.raw = it; draft.dirty = true }, Modifier.fillMaxWidth(), minLines = 14,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), label = { Text(stringResource(Res.string.cr_yaml)) })
                        } else draft.ResourceFields(sources, labels)
                    }
                }
            }
            if (busy) Dialog(onDismissRequest = {}) { CircularProgressIndicator() }
        }
        if (discard) {
            AlertDialog(onDismissRequest = { discard = false }, title = { Text(stringResource(Res.string.cr_discard_hint)) },
                confirmButton = { A13nTextButton(close) { Text(stringResource(Res.string.cr_discard)) } },
                dismissButton = { A13nTextButton({ discard = false }) { Text(stringResource(Res.string.action_cancel)) } })
        }
        preview?.let { review ->
            AlertDialog(onDismissRequest = { preview = null }, title = { Text(stringResource(Res.string.cr_review)) }, text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(review.path, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(if (review.validated) Res.string.cr_validated else Res.string.cr_mcp_validation))
                    Text(if (review.changes.isEmpty()) stringResource(Res.string.cr_format) else stringResource(Res.string.cr_changes, review.changes.joinToString("\n")))
                    if (review.validated && draft.source != null && draft.text == null && draft.raw == null) ResourceHint(Res.string.cr_advanced_hint)
                    if (draft.omittedSecrets) ResourceHint(Res.string.cr_omitted)
                    if (draft.kind == "mcp_server" || draft.kind == "acp_agent") ResourceHint(Res.string.cr_trust)
                }
            }, confirmButton = {
                A13nTextButton({
                    preview = null
                    run {
                        api.ensureCurrent(review.source, review.path, review.id)
                        api.request(review.endpoint, review.body, "PUT")
                        saved()
                    }
                }) { Text(stringResource(Res.string.cr_save)) }
            }, dismissButton = { A13nTextButton({ preview = null }) { Text(stringResource(Res.string.action_cancel)) } })
        }
    }
}
