package com.saurlax.a13ngo

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun NativeFiles(api: ChatApi, thread: ChatThread?) {
    key(api, thread?.id) {
        FilesLoad({ api.filesAccess(thread?.id) }) { access, refresh ->
            val history = remember { mutableStateListOf<FilesLocation>() }
            val location = history.lastOrNull()
            if (location == null) {
                FilesStart(access, thread, refresh) { history.add(FilesLocation(it, !access.files)) }
            } else {
                val back = { history.removeAt(history.lastIndex); Unit }
                BackHandler(onBack = back)
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = back) { Text(stringResource(R.string.mobile_back)) }
                        Text(
                            location.path, Modifier.weight(1f).padding(end = 16.dp),
                            style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider()
                    key(location) {
                        FilesLoad({ api.filesPage(location) }, restart = {
                            history[history.lastIndex] = location.copy(offset = 0, revision = null)
                        }) { page, refreshPage ->
                            val root = location.root ?: page.directory
                            FilesListing(
                                api, location, page, access.git,
                                refresh = {
                                    if (location.revision == null) refreshPage()
                                    else history[history.lastIndex] = location.copy(offset = 0, revision = null)
                                },
                                enter = { path, git -> history.add(FilesLocation(path, git, root)) },
                                changePage = { offset ->
                                    history[history.lastIndex] = FilesLocation(page.directory, location.git, root, offset, page.revision)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : Any> FilesLoad(
    load: suspend () -> T,
    restart: (() -> Unit)? = null,
    content: @Composable (T, () -> Unit) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var issue by remember(attempt) { mutableStateOf<ChatIssue?>(null) }
    var value by remember(attempt) { mutableStateOf<T?>(null) }
    LaunchedEffect(attempt) {
        chatRequest({ issue = it }) { value = withContext(Dispatchers.IO) { load() } }
    }
    val result = value
    val error = issue
    when {
        result != null -> content(result) { attempt++ }
        error != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                val message = when (error.status) {
                    409 -> ChatIssue(R.string.nfiles_changed)
                    413 -> ChatIssue(R.string.nfiles_limit)
                    else -> error
                }
                ChatIssueText(message)
                TextButton(onClick = { restart?.invoke(); attempt++ }) { Text(stringResource(R.string.retry)) }
            }
        }
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
private fun FilesStart(access: FilesAccess, thread: ChatThread?, refresh: () -> Unit, open: (String) -> Unit) {
    var path by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val available = access.files || access.git
    val valid = path.isNotBlank() && '\u0000' !in path && path.codePointCount(0, path.length) <= 4096 &&
        (path.startsWith('/') || path.startsWith("\\\\") || (path.length >= 3 && path[1] == ':' && path[2] in "\\/"))
    fun submit() {
        if (valid) {
            focus.clearFocus()
            open(path)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val label = when {
                    !available -> R.string.nfiles_disabled
                    thread != null -> R.string.nfiles_thread
                    else -> R.string.nfiles_host
                }
                Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = refresh) { Text(stringResource(R.string.nfiles_refresh)) }
            }
            if (available && thread == null) {
                OutlinedTextField(
                    path, { path = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    label = { Text(stringResource(R.string.nfiles_path)) }, singleLine = true,
                    isError = path.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                )
                Button(onClick = { submit() }, enabled = valid, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(stringResource(if (access.files) R.string.nfiles_open else R.string.nfiles_git))
                }
            } else if (available && access.roots.isEmpty()) FilesNotice(R.string.nfiles_no_roots)
        }
        items(access.roots) { root ->
            ListItem(
                headlineContent = { Text(root.path) },
                supportingContent = { Text(root.project ?: thread?.title ?: stringResource(R.string.nfiles_folder)) },
                modifier = Modifier.clickable { open(root.path) },
            )
        }
    }
}

@Composable
private fun FilesListing(
    api: ChatApi,
    location: FilesLocation,
    page: FilesPage,
    gitAvailable: Boolean,
    refresh: () -> Unit,
    enter: (String, Boolean) -> Unit,
    changePage: (Int) -> Unit,
) {
    var preview by remember { mutableStateOf<FilesEntry?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = refresh) { Text(stringResource(R.string.nfiles_refresh)) }
                if (!location.git && gitAvailable) {
                    TextButton(onClick = { enter(page.directory, true) }) { Text(stringResource(R.string.nfiles_git)) }
                }
            }
            if (page.repository != null) {
                Text(
                    listOfNotNull(page.branch, page.repository).joinToString(" · "),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                )
            }
            if (page.entries.isEmpty()) {
                FilesNotice(page.notice ?: if (location.git) R.string.nfiles_clean else R.string.nfiles_empty)
            }
        }
        items(page.entries) { entry ->
            val canOpen = entry.kind != FilesKind.Link && entry.kind != FilesKind.Other
            val modifier = if (!canOpen) Modifier else Modifier.clickable {
                if (entry.kind == FilesKind.Folder) enter(entry.path, false) else preview = entry
            }
            ListItem(
                headlineContent = {
                    val name = if (location.git) entry.path else entry.path.substring(page.directory.length).trimStart(if (page.directory.startsWith('/')) '/' else '\\')
                    Text(name, color = if (entry.kind == FilesKind.Folder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                },
                supportingContent = {
                    val detail = when (entry.kind) {
                        FilesKind.File -> Formatter.formatFileSize(LocalContext.current, entry.size)
                        else -> entry.detail
                    }
                    Text(listOfNotNull(stringResource(entry.kind.label), detail).joinToString(" · "))
                },
                modifier = modifier,
            )
        }
        if (location.offset > 0 || page.next != null) item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = location.offset > 0, onClick = { changePage(location.offset - FILES_PAGE) }) {
                    Text(stringResource(R.string.nfiles_previous))
                }
                Text(stringResource(R.string.nfiles_page, location.offset / FILES_PAGE + 1), style = MaterialTheme.typography.labelMedium)
                TextButton(enabled = page.next != null, onClick = { page.next?.let(changePage) }) {
                    Text(stringResource(R.string.nfiles_next))
                }
            }
        }
    }
    preview?.let { entry ->
        Dialog(onDismissRequest = { preview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(entry.path, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { preview = null }) { Text(stringResource(R.string.mobile_back)) }
                    }
                    HorizontalDivider()
                    FilesLoad({ api.filesPreview(entry, page.repository) }) { data, _ ->
                        if (data.notice != null) FilesNotice(data.notice) else FilesText(data.text, location.git)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilesNotice(label: Int) {
    Text(stringResource(label), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun FilesText(text: String, diff: Boolean) {
    // Avoid measuring the entire file or one enormous line in a single Android text layout.
    val ends = remember(text) {
        buildList {
            var start = 0
            while (start < text.length) {
                var end = minOf(text.length, start + 2048)
                if (end < text.length) {
                    var split = end
                    while (split > start + 1024 && text[split - 1] != '\n') split--
                    if (split > start + 1024) end = split
                    else if (text[end - 1].isHighSurrogate()) end--
                }
                add(end)
                start = end
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    SelectionContainer {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            items(ends.size) { index ->
                val start = if (index == 0) 0 else ends[index - 1]
                val end = ends[index]
                val content = remember(index, text, colors) {
                    buildAnnotatedString {
                        append(text, start, if (text[end - 1] == '\n') end - 1 else end)
                        if (diff) {
                            var line = 0
                            while (line < length) {
                                var next = line
                                while (next < length && text[start + next] != '\n') next++
                                val color = when (text[start + line]) {
                                    '+' -> colors.primary
                                    '-' -> colors.error
                                    '@' -> colors.tertiary
                                    else -> null
                                }
                                if (color != null && (start + line == 0 || text[start + line - 1] == '\n')) {
                                    addStyle(SpanStyle(color = color), line, next)
                                }
                                line = next + 1
                            }
                        }
                    }
                }
                Text(content, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
