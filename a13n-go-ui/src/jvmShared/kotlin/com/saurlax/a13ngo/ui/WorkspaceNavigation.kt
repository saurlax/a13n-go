package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.A13nNavigationItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun WorkspaceContent(state: WorkbenchState, drawerOpen: Boolean, closeDrawer: () -> Unit, content: @Composable () -> Unit) {
    WorkspaceBackHandler(drawerOpen, closeDrawer)
    CompositionLocalProvider(LocalHistoryDisplay provides rememberHistoryDisplay()) {
        val thread = state.selected
        WithDecisionDrafts(state.api.pages, thread?.takeIf { it.awaitingInput }?.id) {
            WithSupportTabs(thread?.id, thread?.project ?: state.project?.id, content)
        }
    }
}

@Composable
internal actual fun MobileShortcut(state: WorkbenchState) {
    if (LocalWorkspaceHost.current.mobile != null) {
        A13nNavigationItem(ChatControl.Panel, stringResource(Res.string.nav_mobile)) { state.panel = Panel.Mobile }
    }
}

@Composable
internal actual fun WorkspacePanels(state: WorkbenchState, keyboardSend: Boolean, open: (ChatThread?) -> Unit) {
    val host = LocalWorkspaceHost.current
    val api = state.api.pages
    val display = LocalHistoryDisplay.current
    val task = state.historyDialog
    val panel = state.panel
    val (thread, action) = task ?: (null to null)
    val target = when (action) {
        HistoryAction.Worker -> WorkspaceTool.Worker
        HistoryAction.Share -> WorkspaceTool.Shares
        HistoryAction.Details -> WorkspaceTool.Details
        else -> null
    }
    fun show(value: WorkspaceThread) {
        state.historyDialog = null
        val same = state.selected?.id == value.id
        open(state.threads.find { it.id == value.id } ?: ChatThread(value.id, value.title))
        if (same) state.refresh() else state.history()
    }
    if (thread != null && action != null && target == null) {
        val row = requireNotNull(thread.history)
        fun finish(refresh: Boolean = true) {
            state.historyDialog = null
            if (refresh) state.refresh()
        }
        key(row.thread.id, action) {
            HistoryActionDialog(api, HistoryTask(row, action), onUpdated = { updated ->
                when (action) {
                    HistoryAction.Fork -> show(updated)
                    HistoryAction.Archive -> if (!row.archived && state.selected?.id == updated.id) open(null)
                    HistoryAction.Pin -> if (!row.pinned) display.collapsed -= "pinned"
                    else -> Unit
                }
                finish(action != HistoryAction.Fork)
            }, onRemoved = { ids ->
                state.removed(ids)
                finish()
            }, onClose = ::finish)
        }
        return
    }
    if (keyboardSend && state.showingSection) {
        Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 20.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 792.dp).fillMaxSize()) {
                if (panel == Panel.Inbox) NativeInbox(api, ::show, showTitle = true)
                else NativeSchedules(api, ::show, showTitle = true)
            }
        }
        return
    }
    if (panel == Panel.Settings) {
        SettingsScreen(state, keyboardSend, ::show)
        return
    }
    if (panel == null && target == null) return
    key(panel, task) {
        val initial = if (panel == Panel.NewChat) WorkspaceTool.NewChat else target
        val selected = if (panel == Panel.NewChat) null else thread ?: state.selected
        val stack = remember { mutableStateListOf<ToolPage>() }
        var setup by remember { mutableStateOf(if (panel == Panel.Setup) {
            if (state.catalog.needsSetup) SetupMode.Workspace else SetupMode.Model
        } else null) }
        val page = stack.lastOrNull() ?: initial?.let { ToolPage(it, selected?.let { t -> WorkspaceThread(t.id, t.title) }) }
        val backHandlers = remember { mutableListOf<() -> Unit>() }
        fun close() {
            if (state.publishing) return
            state.historyDialog = null
            state.panel = null
            if (page != null || panel == Panel.Setup) state.refresh()
        }
        fun back() {
            if (state.publishing) return
            when {
                setup != null && panel != Panel.Setup -> setup = null
                stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
                else -> close()
            }
        }
        val simple = panel in listOf(Panel.Search, Panel.Archive, Panel.Drafts, Panel.Project)
        val dismiss by rememberUpdatedState { backHandlers.lastOrNull()?.invoke() ?: back() }
        Dialog(
            onDismissRequest = { dismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = !state.publishing),
        ) {
            CompositionLocalProvider(LocalDesktopBack provides backHandlers) {
                val search = panel == Panel.Search
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = if (search) Alignment.TopCenter else Alignment.Center) {
                    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
                    val compact = maxWidth < 600.dp
                    val padding = if (compact && !simple) 0.dp else 16.dp
                    val size = if (search) Modifier.padding(top = minOf(64.dp, maxHeight / 10)).widthIn(max = 520.dp).fillMaxWidth()
                        else if (simple) Modifier.widthIn(max = 540.dp).fillMaxWidth()
                        else Modifier.sizeIn(maxWidth = 840.dp, maxHeight = 840.dp).fillMaxSize()
                    Surface(Modifier.padding(padding).then(size), shape = RoundedCornerShape(if (padding == 0.dp) 0.dp else if (search) 12.dp else 18.dp)) {
                        val mode = setup
                        when {
                            mode != null -> Column {
                                GoHeader(if (mode == SetupMode.Realtime) Res.string.live_model else Res.string.settings_models, ::back)
                                NativeSetup(api, mode, onBusy = { state.publishing = it }) { id ->
                                    if (mode == SetupMode.Realtime) host.saveRealtimeModel?.invoke(id)
                                    state.publishing = false
                                    if (panel != Panel.Setup) state.refresh()
                                    back()
                                }
                            }
                            page != null -> key(page) {
                                WorkspaceToolPage(api, page, ::back, { stack.add(ToolPage(it)) },
                                    addModel = { setup = SetupMode.Model }, onThread = { created ->
                                        if (page.tool == WorkspaceTool.NewChat) state.bindNewDraft(created.id)
                                        show(created)
                                    })
                            }
                            search -> Column { SearchPage(state, false, open, ::close) }
                            simple -> Column(Modifier.padding(12.dp)) {
                                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val title = when (panel) {
                                        Panel.Archive -> stringResource(Res.string.archive_title)
                                        Panel.Project -> stringResource(Res.string.choose_project)
                                        else -> stringResource(Res.string.nav_drafts)
                                    }
                                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    ActionIcon(ChatControl.Close, stringResource(Res.string.sch_close), click = ::close)
                                }
                                when (panel) {
                                    Panel.Project -> ProjectPicker(state)
                                    Panel.Archive -> SearchPage(state, true, open)
                                    else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                                        state.drafts.forEach { (id, draft) ->
                                            if (draft.hasContent) item {
                                                val chat = id?.let { state.threads.find { it.id == id } ?: ChatThread(id, null) }
                                                OptionRow(chat?.displayTitle ?: stringResource(Res.string.chat_new),
                                                    draft.text.ifBlank { draft.names.joinToString() }) { open(chat) }
                                            }
                                        }
                                    }
                                }
                            }
                            else -> NativeWorkspacePage(
                                when (panel) {
                                    Panel.Inbox -> WorkspaceSection.Inbox
                                    Panel.Schedules -> WorkspaceSection.Schedules
                                    Panel.Mobile -> WorkspaceSection.Mobile
                                    else -> error("Unexpected panel $panel")
                                },
                                api, onBack = ::back, onThread = ::show,
                                addRealtime = host.saveRealtimeModel?.let { { setup = SetupMode.Realtime } },
                            )
                        }
                    }
                }
            }
        }
    }
}
