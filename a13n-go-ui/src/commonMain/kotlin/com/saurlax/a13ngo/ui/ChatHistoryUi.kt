package com.saurlax.a13ngo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.RefreshPanel
import org.jetbrains.compose.resources.stringResource

internal val ChatThread.displayTitle @Composable get() = title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.chat_new)

@Composable
internal fun NavRow(icon: ChatControl, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowAction(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        ControlIcon(icon)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ChatSidebar(
    state: WorkbenchState, hide: () -> Unit, open: (ChatThread?) -> Unit, compact: Boolean, modifier: Modifier,
    onHistoryNavigation: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val count = state.drafts.values.count { it.hasContent }
    val integrated = LocalWindowTitleBar.current != null
    Column(modifier.fillMaxHeight().background(colors.surfaceVariant)) {
        if (integrated) WorkspaceHeader(leading = true) {
            PanelButton(stringResource(Res.string.nav_hide), hide)
            Spacer(Modifier.weight(1f))
            HistoryNavigation(state, onHistoryNavigation)
        }
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                WorkspaceMark()
                Text("a13n Go", Modifier.weight(1f).padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
                if (!integrated) PanelButton(stringResource(Res.string.nav_hide), hide)
            }
            Spacer(Modifier.height(8.dp))
            val history = historyItems(state, compact, open)
            RefreshPanel(
                refreshing = state.loadingHistory && state.threads.isNotEmpty(),
                onRefresh = { if (!state.loadingHistory) state.history() },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                NavRow(ChatControl.New, stringResource(Res.string.chat_new), !state.writing && (compact || state.selected != null)) { open(null) }
                            }
                            ActionIcon(ChatControl.Settings, stringResource(Res.string.workspace_new_configured), !state.writing) {
                                state.panel = Panel.NewChat
                            }
                        }
                        NavRow(ChatControl.Search, stringResource(Res.string.nav_search), !state.writing) { state.panel = Panel.Search }
                        NavRow(ChatControl.Inbox, stringResource(Res.string.nav_inbox), !state.writing) { state.panel = Panel.Inbox }
                        NavRow(ChatControl.Calendar, stringResource(Res.string.nav_schedules)) { state.panel = Panel.Schedules }
                        NavRow(ChatControl.Memory, stringResource(Res.string.workspace_memory)) { state.panel = Panel.Memory }
                        MobileShortcut(state)
                        if (count > 0) NavRow(ChatControl.Draft, stringResource(Res.string.nav_drafts) + "  $count", !state.writing) { state.panel = Panel.Drafts }
                        HistoryDisplay(state)
                    }
                    if (state.loadingHistory && state.threads.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (state.threads.isEmpty() && !state.loadingHistory) item {
                        Text(stringResource(Res.string.chat_history_empty), Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    history()
                    if (state.next != null) item {
                        TextButton({ state.history(state.next) }, enabled = !state.loadingHistory) { Text(stringResource(Res.string.workspace_load_more)) }
                    }
                }
            }
            NavRow(ChatControl.Archive, stringResource(Res.string.nav_archive), !state.writing) { state.panel = Panel.Archive }
            NavRow(ChatControl.Settings, stringResource(Res.string.nav_settings)) { state.panel = Panel.Settings }
        }
    }
}

@Composable
internal expect fun historyItems(state: WorkbenchState, compact: Boolean, open: (ChatThread?) -> Unit): LazyListScope.() -> Unit

@Composable
internal expect fun HistoryDisplay(state: WorkbenchState)

@Composable
internal expect fun ThreadActions(state: WorkbenchState, thread: ChatThread)

@Composable
internal expect fun MobileShortcut(state: WorkbenchState)
