package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

@Composable
internal expect fun WorkspacePanels(state: WorkbenchState, keyboardSend: Boolean, open: (ChatThread?) -> Unit)

@Composable
internal fun Note(text: String) {
    Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun FilterField(value: String, update: (String) -> Unit, hint: String, close: (() -> Unit)? = null, enter: () -> Unit = {}) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (close == null) 12.dp else 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ControlIcon(ChatControl.Search)
        BasicTextField(value, update, Modifier.weight(1f).focusRequester(focus)
            .semantics { contentDescription = hint }.onPreviewKeyEvent {
                if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { enter(); true } else false
            }, singleLine = true,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            decorationBox = { field ->
                Box {
                    if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    field()
                }
            })
        if (close != null) ActionIcon(ChatControl.Close, stringResource(Res.string.sch_close), click = close)
    }
    HorizontalDivider()
}

@Composable
internal fun SearchPage(state: WorkbenchState, archived: Boolean, open: (ChatThread?) -> Unit, close: (() -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    var cursor by remember(query) { mutableStateOf<String?>(null) }
    var results by remember(query) { mutableStateOf(ChatPage<ChatThread>(emptyList(), null)) }
    var loading by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query, cursor) {
        loading = true
        issue = null
        try {
            if (query.isNotBlank() && cursor == null) delay(180)
            val page = state.api.history(cursor, query.trim(), archived)
            results = page.copy(items = (results.items + page.items).distinctBy { it.id })
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { issue = e.message ?: "Search failed" }
        finally { loading = false }
    }
    FilterField(query, { query = it.take(512) }, stringResource(Res.string.search_hint), close) { results.items.firstOrNull()?.let(open) }
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (issue != null) Note(issue!!)
    else if (!loading && results.items.isEmpty() && (archived || query.isNotBlank())) Note(if (archived && query.isBlank()) stringResource(Res.string.archive_empty) else stringResource(Res.string.search_empty))
    LazyColumn(Modifier.heightIn(max = 420.dp)) {
        items(results.items, key = { it.id }) { thread ->
            SearchResult(state, thread) { open(thread) }
        }
        results.next?.let { next -> item { A13nTextButton({ cursor = next }, enabled = !loading) { Text(stringResource(Res.string.workspace_load_more)) } } }
    }
}

@Composable
internal expect fun SearchResult(state: WorkbenchState, thread: ChatThread, open: () -> Unit)
