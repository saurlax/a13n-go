package com.saurlax.a13ngo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
internal fun NativeExtensions(api: ChatApi, section: String, configure: () -> Unit) {
    key(api, section) {
        val scope = rememberCoroutineScope()
        val actions = remember { ExtensionActions(scope) }
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(configure, enabled = !actions.busy, modifier = Modifier.weight(1f, fill = false)) {
                    Text(stringResource(R.string.ext_configure))
                }
                Spacer(Modifier.weight(0.1f))
                TextButton(actions::refresh, enabled = !actions.busy) { Text(stringResource(R.string.ext_refresh)) }
            }
            if (actions.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
            actions.issue?.let { ChatIssueText(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            when (section) {
                "skills" -> ExtensionSkills(api, actions)
                "mcp" -> ExtensionMcp(api, actions)
                "environments" -> ExtensionEnvironments(api, actions)
            }
        }
        actions.confirmation?.let { pending ->
            AlertDialog(
                onDismissRequest = { actions.confirmation = null },
                title = { Text(pending.title) },
                text = { Text(pending.message, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = {
                    TextButton({ actions.confirmation = null; actions.run(pending.operation) }, enabled = !actions.busy) {
                        Text(pending.title)
                    }
                },
                dismissButton = {
                    TextButton({ actions.confirmation = null }) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }
    }
}

internal data class ExtensionConfirmation(val title: String, val message: String, val operation: suspend () -> Unit)

internal class ExtensionActions(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var issue by mutableStateOf<ChatIssue?>(null)
    var confirmation by mutableStateOf<ExtensionConfirmation?>(null)
    var revision by mutableIntStateOf(0)
        private set

    fun refresh() { revision++ }

    fun run(operation: suspend () -> Unit) {
        if (busy) return
        issue = null
        busy = true
        scope.launch {
            try { chatRequest({ issue = it }, operation) } finally { busy = false }
        }
    }
}

internal fun JSONObject.extensionText(key: String) = if (isNull(key)) "" else getString(key)

internal suspend fun ChatApi.extensionPost(path: String, body: JSONObject): String = extensionPost(path, body) { request ->
    request.inputStream.bufferedReader().use { it.readText() }
}

// Discovery, OAuth setup and envd installation can outlast ordinary chat requests.
internal suspend fun <T> ChatApi.extensionPost(path: String, body: JSONObject, read: (HttpURLConnection) -> T): T = withContext(Dispatchers.IO) {
    connection(path, "POST", "application/json", write = { request ->
        request.readTimeout = 330_000
        request.doOutput = true
        request.setRequestProperty("Content-Type", "application/json")
        request.outputStream.use { it.write(body.toString().toByteArray()) }
    }, read = read)
}

@Composable
internal fun ExtensionNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ExtensionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
internal fun ExtensionChoice(label: String, choices: List<String>, enabled: Boolean, choose: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }, Modifier.fillMaxWidth(), enabled = enabled && choices.isNotEmpty()) {
            Text(label, Modifier.weight(1f))
            Text("▾")
        }
        DropdownMenu(expanded, { expanded = false }) {
            choices.forEachIndexed { index, name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; choose(index) })
            }
        }
    }
}
