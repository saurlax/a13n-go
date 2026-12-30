package com.saurlax.a13ngo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.RefreshPanel
import org.jetbrains.compose.resources.stringResource

internal val ChatThread.displayTitle @Composable get() = title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.chat_new)

@Composable
internal fun NavRow(icon: ChatControl, text: String, enabled: Boolean = true, desktop: Boolean = false, active: Boolean = false, onClick: () -> Unit) {
    val highlight = if (active) Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp))
        .semantics { selected = true } else Modifier
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).then(highlight).rowAction(enabled = enabled, onClick = onClick)
        .heightIn(min = if (desktop) 30.dp else 48.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ControlIcon(icon, size = if (desktop) 16.dp else 18.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, fontSize = if (desktop) 13.sp else 14.sp)
    }
}

@Composable
internal fun ChatSidebar(
    state: WorkbenchState, hide: () -> Unit, open: (ChatThread?) -> Unit, compact: Boolean, desktop: Boolean, modifier: Modifier,
    workspaceLabel: String, onHistoryNavigation: () -> Unit,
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
        val alignHeaders = !integrated && !compact
        Column(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = 8.dp, top = if (alignHeaders) 0.dp else 8.dp)) {
            val brandRow = if (alignHeaders) Modifier.height(WorkspaceHeaderHeight) else Modifier
            if (!integrated) Row(brandRow.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                WorkspaceMark()
                Text("a13n Go", Modifier.weight(1f).padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
                PanelButton(stringResource(Res.string.nav_hide), hide)
            }
            Spacer(Modifier.height(if (integrated) 5.dp else 8.dp))
            val history = historyItems(state, compact, open)
            RefreshPanel(
                refreshing = state.loadingHistory && state.threads.isNotEmpty(),
                onRefresh = { if (!state.loadingHistory) state.history() },
                modifier = Modifier.weight(1f),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        NavRow(ChatControl.Plus, stringResource(Res.string.nav_new), !state.writing, desktop) { open(null) }
                        NavRow(ChatControl.Search, stringResource(Res.string.nav_search), !state.writing, desktop) { state.panel = Panel.Search }
                        NavRow(ChatControl.Inbox, stringResource(Res.string.nav_inbox), !state.writing, desktop, active = state.panel == Panel.Inbox) { state.panel = Panel.Inbox }
                        NavRow(ChatControl.Calendar, stringResource(Res.string.nav_schedules), desktop = desktop, active = state.panel == Panel.Schedules) { state.panel = Panel.Schedules }
                        MobileShortcut(state)
                        if (count > 0) NavRow(ChatControl.Draft, stringResource(Res.string.nav_drafts) + "  $count", !state.writing, desktop) { state.panel = Panel.Drafts }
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
            WorkspaceMenu(state, workspaceLabel)
        }
    }
}

@Composable
private fun WorkspaceMenu(state: WorkbenchState, label: String) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().rowAction { expanded = true }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkspaceMark()
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ControlIcon(ChatControl.Down, size = 16.dp)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, modifier = Modifier.width(240.dp),
            shape = RoundedCornerShape(12.dp), containerColor = MaterialTheme.colorScheme.surface) {
            DropdownMenuItem(text = { Text(stringResource(Res.string.nav_settings)) },
                leadingIcon = { ControlIcon(ChatControl.Settings) }, onClick = {
                    expanded = false
                    state.panel = Panel.Settings
                })
            DropdownMenuItem(text = { Text(stringResource(Res.string.nav_archive)) },
                leadingIcon = { ControlIcon(ChatControl.Archive) }, enabled = !state.writing, onClick = {
                    expanded = false
                    state.panel = Panel.Archive
                })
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
