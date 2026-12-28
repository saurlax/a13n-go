package com.saurlax.a13ngo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.DateTimeParseException

private enum class ShareScope(val wire: String, val title: Int) {
    Thread("thread", R.string.share_thread), Project("project", R.string.chat_history_project),
}
private data class ShareTarget(val scope: ShareScope, val option: ShareOption)
private data class ShareGrant(val id: String, val prompt: Boolean, val created: String, val expires: String?)
private enum class ShareAction(val label: Int) {
    Create(R.string.share_create), Edit(R.string.share_change), Revoke(R.string.share_revoke),
}
private data class ShareChange(val action: ShareAction, val grant: ShareGrant? = null)

private fun shareTime(value: String): String = try {
    OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM))
} catch (_: DateTimeParseException) {
    value
}

private suspend fun ChatApi.activeLinks(target: ShareTarget): WorkspacePage<ShareGrant> {
    val path = "/api/shares?scope=${target.scope.wire}&target_id=${Uri.encode(target.option.id)}"
    val links = JSONArray(response(path, null, "GET"))
    return WorkspacePage(List(links.length()) {
        val grant = links.getJSONObject(it)
        ShareGrant(grant.getString("share_id"), grant.getString("permission") == "prompt",
            shareTime(grant.getString("created_at")), (grant.opt("expires_at") as? String)?.let(::shareTime))
    }, null)
}

@Composable
internal fun NativeShares(api: ChatApi, thread: ChatThread?) {
    key(api, thread?.id) {
        var target by remember { mutableStateOf(thread?.let {
            ShareTarget(ShareScope.Thread, ShareOption(it.id, it.title ?: it.id))
        }) }
        var picker by remember { mutableStateOf<ShareScope?>(null) }
        var writing by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShareScope.entries.forEach { choice ->
                    OutlinedButton(onClick = { picker = choice }, enabled = !writing, modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                        Text(stringResource(choice.title))
                    }
                }
            }
            val selected = target
            if (selected == null) {
                Text(stringResource(R.string.share_choose), Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else key(selected) { ShareLinks(api, selected) { writing = it } }
        }
        picker?.let { choice ->
            ShareOptionDialog(stringResource(choice.title), { picker = null }, {
                target = ShareTarget(choice, it)
                picker = null
            }, api = api, threads = choice == ShareScope.Thread)
        }
    }
}

@Composable
private fun ShareLinks(api: ChatApi, target: ShareTarget, setWriting: (Boolean) -> Unit) {
    val links = remember { WorkspaceItems { api.activeLinks(target) } }
    val scope = rememberCoroutineScope()
    var change by remember { mutableStateOf<ShareChange?>(null) }
    var createdLink by remember { mutableStateOf<String?>(null) }
    val title = stringResource(target.scope.title) + " · " + target.option.label
    LaunchedEffect(links) { links.load() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (Uri.parse(api.origin).host == "127.0.0.1") {
                Text(stringResource(R.string.share_loopback), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = { change = ShareChange(ShareAction.Create) }, enabled = !links.busy && links.issue == null,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.share_create)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.share_active), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(enabled = !links.busy, onClick = { scope.launch { links.refresh() } }) {
                    Text(stringResource(R.string.share_refresh))
                }
            }
            when {
                links.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                links.issue != null -> ShareReadIssue(links.issue!!) { scope.launch { links.refresh() } }
                links.items.isEmpty() -> Text(stringResource(R.string.share_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(links.items, key = { it.id }) { grant ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(if (grant.prompt) R.string.share_prompt else R.string.share_view), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.share_created, grant.created), style = MaterialTheme.typography.bodyMedium)
                    Text(grant.expires?.let { stringResource(R.string.share_expires, it) } ?: stringResource(R.string.share_never),
                        style = MaterialTheme.typography.bodyMedium)
                    Text(grant.id, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { change = ShareChange(ShareAction.Edit, grant) }, enabled = !links.busy && links.issue == null) {
                            Text(stringResource(R.string.share_change))
                        }
                        TextButton(onClick = { change = ShareChange(ShareAction.Revoke, grant) }, enabled = !links.busy && links.issue == null,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                            Text(stringResource(R.string.share_revoke))
                        }
                    }
                }
            }
        }
    }
    change?.let { pending ->
        ShareConfirmation(target, pending, { change = null }) { prompt, hours ->
            if (change == null || links.busy) return@ShareConfirmation
            change = null
            setWriting(true)
            scope.launch {
                try {
                    links.mutate {
                        val permission = if (prompt) "prompt" else "view"
                        val path = "/api/shares"
                        when (pending.action) {
                            ShareAction.Create -> {
                                val result = api.request(path, JSONObject().put("scope", target.scope.wire)
                                    .put("target_id", target.option.id).put("permission", permission)
                                    .put("lifetime_hours", hours ?: JSONObject.NULL))
                                val id = result.getJSONObject("grant").getString("share_id")
                                createdLink = "${api.origin}/share/${Uri.encode(id)}#key=${Uri.encode(result.getString("key"))}"
                            }
                            ShareAction.Edit -> api.request("$path/${Uri.encode(pending.grant!!.id)}",
                                JSONObject().put("permission", permission), "PATCH")
                            ShareAction.Revoke -> api.response("$path/${Uri.encode(pending.grant!!.id)}", null, "DELETE")
                        }
                    }
                } finally { setWriting(false) }
            }
        }
    }
    createdLink?.let { link -> ShareDelivery(link) { createdLink = null } }
}

@Composable
private fun ShareConfirmation(target: ShareTarget, change: ShareChange, dismiss: () -> Unit, confirm: (Boolean, Int?) -> Unit) {
    val grant = change.grant
    var prompt by remember { mutableStateOf(grant?.prompt == true) }
    var hours by remember { mutableStateOf<Int?>(24) }
    val revoke = change.action == ShareAction.Revoke
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(change.action.label)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(target.scope.title) + " · " + target.option.label, style = MaterialTheme.typography.titleMedium)
            Text(target.option.id, style = MaterialTheme.typography.labelSmall)
            if (grant != null) Text(grant.id, style = MaterialTheme.typography.labelSmall)
            if (revoke) {
                Text(stringResource(R.string.share_revoke_warning))
            } else {
                Text(stringResource(if (target.scope == ShareScope.Project) R.string.share_project_warning else R.string.share_thread_warning))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(prompt, { prompt = it })
                    Text(stringResource(R.string.share_allow))
                }
                if (grant == null) {
                    Text(stringResource(R.string.share_duration), style = MaterialTheme.typography.titleSmall)
                    Column {
                        for ((duration, label) in listOf(1 to R.string.share_hour, 24 to R.string.share_day,
                            168 to R.string.share_week, null to R.string.share_never)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(hours == duration, { hours = duration })
                                Text(stringResource(label))
                            }
                        }
                    }
                }
                Text(stringResource(if (prompt) R.string.share_prompt_warning else R.string.share_view),
                    color = if (prompt) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
    }, confirmButton = {
        TextButton(enabled = revoke || grant == null || grant.prompt != prompt, onClick = { confirm(prompt, hours) }) {
            Text(stringResource(change.action.label))
        }
    }, dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } })
}

@Composable
private fun ShareDelivery(link: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.share_ready)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.share_once, Uri.parse(link).authority.orEmpty()))
            OutlinedButton(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), onClick = {
                val clip = ClipData.newPlainText(null, link)
                clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                copied = true
            }) { Text(stringResource(if (copied) R.string.share_copied else R.string.share_copy)) }
        }
    }, confirmButton = {
        Button(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
            context.startActivity(Intent.createChooser(send, null))
        }) { Text(stringResource(R.string.share_send)) }
    }, dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.inbox_close)) } })
}
