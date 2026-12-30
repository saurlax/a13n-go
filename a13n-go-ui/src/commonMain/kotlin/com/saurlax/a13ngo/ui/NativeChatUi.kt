package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.workspace.NativeAppearance
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.RefreshPanel
import com.saurlax.a13ngo.ui.workspace.horizontalResizeIcon
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

class ChatSession internal constructor(internal val state: WorkbenchState) {
    val selected get() = state.selected
    val busy get() = state.writing || state.publishing || state.historyDialog != null
    val attachments get() = state.draft.attachments

    fun open(thread: ChatThread?) {
        state.historyDialog = null
        state.navigate(thread)
    }

    fun refresh() = state.refresh()
}

@Composable
fun rememberChatSession(api: ChatUiApi, initial: ChatThread? = null, appearance: NativeAppearance = NativeAppearance.System): ChatSession {
    val scope = rememberCoroutineScope()
    val session = remember(api) { ChatSession(WorkbenchState(api, scope).also { it.appearance = appearance }) }
    LaunchedEffect(session) { if (initial != null) session.open(initial) }
    DisposableEffect(session) {
        onDispose { session.state.drafts.values.forEach { it.attachments?.dispose() } }
    }
    return session
}

@Composable
fun WorkspaceUi(session: ChatSession, workspaceLabel: String, modifier: Modifier = Modifier, keyboardSend: Boolean = true) {
    val state = session.state
    val dark = when (state.appearance) {
        NativeAppearance.Dark -> true
        NativeAppearance.Light -> false
        NativeAppearance.System -> isSystemInDarkTheme()
    }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (focused && state.returningFromWeb) {
            state.returningFromWeb = false
            state.refresh()
        }
    }
    A13nGoTheme(dark) {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ChatScreen(state, workspaceLabel, Modifier, keyboardSend)
        }
    }
}

@Composable
private fun ChatScreen(state: WorkbenchState, workspaceLabel: String, modifier: Modifier, keyboardSend: Boolean) {
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var expanded by remember { mutableStateOf(true) }
    var supportWidth by remember { mutableStateOf(390.dp) }
    var width by remember { mutableStateOf(220.dp) }
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        state.refresh()
    }
    LaunchedEffect(state.panel == Panel.Settings) {
        if (keyboardSend && state.panel != Panel.Settings) focus.requestFocus()
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxWidth <= 760.dp
        val short = maxHeight < 360.dp
        val drawer = key(compact) { rememberDrawerState(DrawerValue.Closed) }
        val section = keyboardSend && state.showingSection
        val support = state.supportOpen && !section
        val split = support && maxWidth >= 820.dp
        val overlay = support && !split
        val pinned = !compact && expanded && (!split || maxWidth >= width + 800.dp)
        val available = maxWidth - if (pinned) width else 0.dp
        val rightWidth = minOf(supportWidth, available - 440.dp)
        val narrowChat = compact || (split && available - rightWidth < 620.dp)
        val integrated = LocalWindowTitleBar.current != null
        val inlineNavigation = if (integrated) !pinned && maxWidth >= 400.dp else !compact
        val maximum = minOf(360.dp, maxWidth - (if (split) 800.dp else 480.dp)).coerceAtLeast(220.dp)
        fun hide() {
            if (compact) scope.launch { drawer.close() } else expanded = false
        }
        fun open(thread: ChatThread?) {
            state.navigate(thread)
            if (compact) hide()
        }
        fun toggleSidebar() {
            if (split && !pinned && maxWidth < width + 800.dp) {
                state.supportOpen = false
                expanded = true
            } else if (!compact) expanded = !expanded
            else scope.launch { if (drawer.isOpen) drawer.close() else drawer.open() }
        }
        val shortcuts = Modifier.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && section && !drawer.isOpen) { state.panel = null; true }
            else if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && overlay) { state.supportOpen = false; true }
            else if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && compact && drawer.isOpen) { hide(); true }
            else if (it.type != KeyEventType.KeyDown || !(it.isCtrlPressed || it.isMetaPressed) || state.writing) false
            else when (it.key) {
                Key.F, Key.K -> { state.panel = Panel.Search; true }
                Key.N -> { open(null); true }
                Key.B -> { toggleSidebar(); true }
                Key.Comma -> { state.panel = Panel.Settings; true }
                else -> false
            }
        }.focusRequester(focus).focusable()
        val sidebar: @Composable () -> Unit = {
            ChatSidebar(state, ::hide, ::open, compact, Modifier.width(if (compact) 280.dp else minOf(width, maximum)),
                workspaceLabel = workspaceLabel, onHistoryNavigation = { if (compact) hide() },
                openSection = { panel ->
                    state.panel = panel
                    if (keyboardSend && compact) hide()
                })
        }
        val conversation = key(state.api, state.selected?.id) { rememberSaveableStateHolder() }
        val content: @Composable () -> Unit = {
            Row(Modifier.fillMaxSize()) {
                if (pinned) {
                    Box {
                        sidebar()
                        Box(Modifier.align(Alignment.CenterEnd).width(8.dp).fillMaxHeight()
                            .pointerHoverIcon(horizontalResizeIcon)
                            .draggable(rememberDraggableState { delta ->
                                width = (minOf(width, maximum) + with(density) { delta.toDp() }).coerceIn(220.dp, maximum)
                            }, Orientation.Horizontal))
                    }
                }
                if (section) Column(Modifier.weight(1f).fillMaxHeight()) {
                    WorkspaceHeader(leading = !pinned) {
                        if (!pinned) PanelButton(stringResource(Res.string.nav_show), ::toggleSidebar)
                        ActionIcon(ChatControl.Back, stringResource(Res.string.mobile_back)) { state.panel = null }
                    }
                    WorkspacePanels(state, keyboardSend, ::open)
                } else Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    WorkspaceHeader(leading = !pinned) {
                        if (!pinned) PanelButton(stringResource(Res.string.nav_show), ::toggleSidebar)
                        if (inlineNavigation) HistoryNavigation(state)
                        val thread = state.selected
                        val title = Modifier.weight(1f).fillMaxHeight()
                        Box(if (integrated) title else title.pointerInput(state) {
                            detectTapGestures(onDoubleTap = { if (!state.writing) state.openWorkspace() })
                        }, contentAlignment = Alignment.CenterStart) {
                            Text(thread?.displayTitle ?: stringResource(Res.string.chat_new), Modifier.padding(horizontal = 10.dp),
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!state.supportOpen) ActionIcon(ChatControl.Support, stringResource(Res.string.support_open)) {
                            state.supportOpen = true
                        }
                        if (thread != null) {
                            val current = state.threads.find { it.id == thread.id } ?: thread
                            ThreadActions(state, current)
                        }
                        if (!pinned && thread != null) ActionIcon(ChatControl.New, stringResource(Res.string.chat_new), !state.writing) { open(null) }
                    }
                    RefreshPanel(
                        refreshing = state.loadingChat && state.messages.isNotEmpty(),
                        onRefresh = { if (!state.writing && !state.loadingChat) state.refresh() },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                            conversation.SaveableStateProvider("conversation") {
                                Conversation(state, narrowChat, short, keyboardSend)
                            }
                        }
                    }
                }
                if (split) {
                    Box(Modifier.width(rightWidth).fillMaxHeight()) {
                        SupportPane(state, false)
                        Box(Modifier.width(8.dp).fillMaxHeight().pointerHoverIcon(horizontalResizeIcon)
                            .draggable(rememberDraggableState { delta ->
                                supportWidth = (rightWidth - with(density) { delta.toDp() }).coerceIn(330.dp, available - 440.dp)
                            }, Orientation.Horizontal)) {
                            VerticalDivider()
                        }
                    }
                }
            }
        }
        val chat = rememberSaveableStateHolder()
        val settings = state.panel == Panel.Settings
        LaunchedEffect(settings) {
            if (settings && drawer.isOpen) drawer.snapTo(DrawerValue.Closed)
        }
        WorkspaceContent(state, compact && drawer.isOpen, ::hide) {
            if (!settings) chat.SaveableStateProvider("chat") {
                Box(shortcuts) {
                    if (compact) {
                        ModalNavigationDrawer(drawerState = drawer,
                            drawerContent = { ModalDrawerSheet(Modifier.width(280.dp)) { sidebar() } }) { content() }
                    } else content()
                }
                if (overlay) SupportPane(state, true)
            }
            if (!section) WorkspacePanels(state, keyboardSend, ::open)
        }
    }
}

@Composable
private fun ColumnScope.Conversation(state: WorkbenchState, compact: Boolean, short: Boolean, keyboardSend: Boolean) {
    val thread = state.selected
    val column = Modifier.padding(horizontal = if (compact) 16.dp else 42.dp).widthIn(max = 748.dp).fillMaxWidth()
    state.issue?.let { issue ->
        Row(column, verticalAlignment = Alignment.CenterVertically) {
            Text(issue, Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            A13nTextButton(state::refresh, enabled = !state.writing) { Text(stringResource(Res.string.ext_refresh)) }
            if (!state.readFailed) ActionIcon(ChatControl.Close, stringResource(Res.string.sch_close)) { state.issue = null }
        }
    }
    if (thread == null) {
        Spacer(Modifier.weight(1f))
        if (!short) {
            Text(stringResource(Res.string.chat_welcome), fontSize = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp)
            A13nTextButton({ state.panel = Panel.Project }, enabled = !state.writing) {
                ControlIcon(ChatControl.Folder)
                Spacer(Modifier.width(7.dp))
                val project = state.project
                Text(project?.name ?: stringResource(Res.string.thopt_no_project), maxLines = 1, overflow = TextOverflow.Ellipsis)
                ControlIcon(ChatControl.Down)
            }
            Spacer(Modifier.height(8.dp))
        }
    } else {
        key(thread.id) {
            ChatTimeline(state, column.weight(1f))
        }
    }
    if (state.catalog.needsSetup) {
        Row(column.padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            A13nTextButton({ state.panel = Panel.Setup }) { Text(stringResource(Res.string.setup_workspace)) }
        }
    }
    if (thread != null) key(thread.id) {
        ComposerStatus(state, column)
    }
    if (thread?.awaitingInput == true) DecisionBar(state)
    if (thread?.archived == true) {
        A13nTextButton({ state.edit(thread, ChatEdit.Archive, "false") }, enabled = !state.writing) { Text(stringResource(Res.string.chat_restore)) }
    } else {
        ChatComposer(state, column, keyboardSend = keyboardSend, short = short)
    }
    if (thread == null) Spacer(Modifier.weight(1.35f))
    Spacer(Modifier.height(if (short) 6.dp else 20.dp))
}

@Composable
internal expect fun WorkspaceContent(state: WorkbenchState, drawerOpen: Boolean, closeDrawer: () -> Unit, content: @Composable () -> Unit)

@Composable
internal expect fun ComposerStatus(state: WorkbenchState, modifier: Modifier)

@Composable
internal expect fun SupportPane(state: WorkbenchState, overlay: Boolean)
