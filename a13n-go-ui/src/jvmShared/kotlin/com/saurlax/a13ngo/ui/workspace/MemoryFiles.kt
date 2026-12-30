package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray

private data class MemoryEntry(val path: String, val size: Long, val description: String?)

@Composable
internal fun NativeMemory(api: WorkspaceApi) {
    var project by remember(api) { mutableStateOf<ShareOption?>(null) }
    var choosing by remember(api) { mutableStateOf(false) }
    val global = stringResource(Res.string.memory_global)
    key(api, project) {
        val projectQuery = project?.let { "project_id=${encodePath(it.id)}" }.orEmpty()
        val files = remember {
            WorkspaceItems {
                val path = if (projectQuery.isEmpty()) "/api/memory/files" else "/api/memory/files?$projectQuery"
                val rows = JSONArray(api.response(path, null, "GET"))
                WorkspacePage(List(rows.length()) {
                    val row = rows.getJSONObject(it)
                    MemoryEntry(row.getString("path"), row.getLong("size"), row.opt("description") as? String)
                }, null)
            }
        }
        val scope = rememberCoroutineScope()
        var search by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf<String?>(null) }
        val matches = remember(files.items, search) {
            val query = search.trim()
            if (query.isEmpty()) files.items else files.items.filter {
                it.path.contains(query, true) || it.description?.contains(query, true) == true
            }
        }
        LaunchedEffect(files) { files.load() }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                A13nButton({ choosing = true }, Modifier.weight(1f), outlined = true) {
                    Text(project?.label ?: global, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                A13nTextButton({ scope.launch { files.refresh() } }, enabled = !files.busy) { Text(stringResource(Res.string.share_refresh)) }
            }
            A13nTextField(search, { search = it }, Modifier.fillMaxWidth().padding(top = 6.dp),
                hint = stringResource(Res.string.memory_search))
            Text(stringResource(Res.string.memory_read_only), Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            when {
                files.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                files.issue != null -> ShareReadIssue(files.issue!!) { scope.launch { files.refresh() } }
                matches.isEmpty() -> Text(stringResource(if (files.items.isEmpty()) Res.string.memory_empty else Res.string.share_no_results))
            }
            key(search) {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(matches, key = { it.path }) { entry ->
                        Card(onClick = { selected = entry.path }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(entry.path, style = MaterialTheme.typography.titleSmall)
                                entry.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                Text(fileSize(entry.size),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        selected?.let { path -> MemoryReader(api, projectQuery, path) { selected = null } }
    }
    if (choosing) ShareOptionDialog(stringResource(Res.string.memory_scope), { choosing = false }, {
        project = it
        choosing = false
    }, api = api) {
        A13nTextButton({ project = null; choosing = false }) { Text(global) }
    }
}

@Composable
private fun MemoryReader(api: WorkspaceApi, projectQuery: String, path: String, close: () -> Unit) {
    var text by remember { mutableStateOf<String?>(null) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    LaunchedEffect(retry) {
        issue = null
        chatRequest({ issue = it }) {
            val scope = if (projectQuery.isEmpty()) "" else "&$projectQuery"
            text = api.request("/api/memory/file?path=${encodePath(path)}$scope").getString("text")
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(path, maxLines = 3, overflow = TextOverflow.MiddleEllipsis) }, text = {
        Column {
            issue?.let { ShareReadIssue(it) { retry++ } }
            val body = text
            if (body == null) {
                if (issue == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (body.isEmpty()) {
                Text(stringResource(Res.string.memory_blank))
            } else {
                A13nTextField(search, { search = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    label = { Text(stringResource(Res.string.memory_find)) }, singleLine = true)
                val highlight = MaterialTheme.colorScheme.tertiaryContainer
                val foreground = MaterialTheme.colorScheme.onTertiaryContainer
                val content = remember(body, search, highlight, foreground) {
                    buildAnnotatedString {
                        append(body)
                        if (search.isNotEmpty()) {
                            val style = SpanStyle(color = foreground, background = highlight)
                            var start = body.indexOf(search, ignoreCase = true)
                            while (start >= 0) {
                                addStyle(style, start, start + search.length)
                                start = body.indexOf(search, start + search.length, true)
                            }
                        }
                    }
                }
                if (search.isNotEmpty() && content.spanStyles.isEmpty()) Text(stringResource(Res.string.share_no_results))
                SelectionContainer { Text(content, Modifier.verticalScroll(rememberScrollState())) }
            }
        }
    }, confirmButton = { A13nTextButton(onClick = close) { Text(stringResource(Res.string.inbox_close)) } })
}
