package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun HistoryDisplay(state: WorkbenchState) {
    val display = LocalHistoryDisplay.current
    Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(if (display.grouping == HistoryGrouping.Projects) Res.string.chat_history_project else display.grouping.label), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        HistoryDisplayMenu(display.grouping, display::groupBy, display.fields, display::toggle)
    }
}

@Composable
internal actual fun historyItems(state: WorkbenchState, compact: Boolean, open: (ChatThread?) -> Unit): LazyListScope.() -> Unit {
    val display = LocalHistoryDisplay.current
    val threads = remember(state.threads) { state.threads.associateBy { it.id } }
    val sections = remember(threads, display.grouping) {
        groupHistory(threads.values.mapNotNull { it.history }, display.grouping)
    }
    return {
        sections.forEach { section ->
            val expanded = section.id !in display.collapsed
            if (section.title != null || section.label != null) {
                item(key = section.id) {
                    HistoryHeading(section, expanded) {
                        display.collapsed = if (expanded) display.collapsed + section.id else display.collapsed - section.id
                    }
                }
            }
            if (expanded) {
                val rows = display.arrange(section)
                itemsIndexed(rows, key = { _, row -> "thread:" + row.thread.id }) { index, row ->
                    val thread = threads.getValue(row.thread.id)
                    HistoryRow(
                        row, state.panel == null && state.selected?.id == thread.id, metadata = { HistoryRowMetadata(row, display.fields) },
                        enabled = !state.writing,
                        canOpen = state.panel != null || compact || state.selected?.id != thread.id || state.readFailed || row.readReceipt != null,
                        sortable = display.grouping == HistoryGrouping.Projects && !row.pinned,
                        canMoveUp = rows.getOrNull(index - 1)?.bucket == row.bucket,
                        canMoveDown = rows.getOrNull(index + 1)?.bucket == row.bucket,
                        onAction = { action ->
                            when (action) {
                                HistoryAction.Up -> display.move(section.id, rows, index, -1)
                                HistoryAction.Down -> display.move(section.id, rows, index, 1)
                                else -> state.historyAction(thread, action)
                            }
                        },
                        open = { open(thread) },
                    )
                }
            }
        }
    }
}

@Composable
internal actual fun SearchResult(state: WorkbenchState, thread: ChatThread, open: () -> Unit) {
    val row = requireNotNull(thread.history)
    HistoryRow(row, state.selected?.id == thread.id, metadata = { HistoryRowMetadata(row, LocalHistoryDisplay.current.fields) },
        enabled = !state.writing, onAction = { state.historyAction(thread, it) }, open = open)
}

@Composable
internal actual fun ThreadActions(state: WorkbenchState, thread: ChatThread) {
    val row = thread.history ?: return
    HistoryActions(row, !state.writing) { state.historyAction(thread, it) }
}

@Composable
internal actual fun DecisionBar(state: WorkbenchState) {
    val id = state.selected?.id ?: return
    ChatDecisions(state.api.pages, id, state::decisionsResolved)
}

@Composable
internal actual fun ChatTimeline(state: WorkbenchState, modifier: Modifier) {
    val api = state.api.pages
    val id = state.selected?.id ?: return
    val running = state.running
    var live by remember(api, id, running) { mutableStateOf(emptyList<ChatMessage>()) }
    LaunchedEffect(api, id, running) {
        if (running) api.liveChat(id).collect { live = it }
    }
    val rows = remember(state.messages, live) {
        val savedToolIds = state.messages.mapNotNull { row ->
            (row.content as? ChatContent.Tool)?.let { it.call?.id ?: it.result?.id }
        }.toSet()
        val additions = live.filter { row ->
            val tool = row.content as? ChatContent.Tool
            (tool?.call?.id ?: tool?.result?.id) !in savedToolIds
        }
        pairToolResults(state.messages + additions).asReversed()
    }
    LazyColumn(modifier, reverseLayout = true, contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Top)) {
        if (running || state.loadingChat) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        items(rows, key = { it.key }) { ChatTranscriptRow(it, api, running) }
        if (state.older != null) item {
            A13nTextButton(onClick = state::loadOlder, enabled = !state.loadingOlder && !running) {
                Text(stringResource(if (state.loadingOlder) Res.string.chat_loading else Res.string.chat_earlier))
            }
        }
    }
}
