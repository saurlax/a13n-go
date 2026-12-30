package com.saurlax.a13ngo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingsScreen(state: WorkbenchState, keyboardSend: Boolean, onThread: (WorkspaceThread) -> Unit) {
    val host = LocalWorkspaceHost.current
    val api = state.api.pages
    val stack = remember { mutableStateListOf<ToolPage>() }
    val page = stack.lastOrNull()
    var preferences by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf<SetupMode?>(null) }
    val handlers = remember { mutableListOf<() -> Unit>() }
    val navigationScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    fun close() {
        if (state.publishing) return
        state.panel = null
        state.refresh()
    }
    fun back() {
        if (state.publishing) return
        when {
            setup != null -> setup = null
            page != null -> stack.removeAt(stack.lastIndex)
            preferences -> preferences = false
            else -> close()
        }
    }
    WorkspaceBackHandler(onBack = ::back)
    LaunchedEffect(page, setup, preferences, state.appearance) {
        if (keyboardSend) focus.requestFocus()
    }
    CompositionLocalProvider(LocalDesktopBack provides handlers) {
        BoxWithConstraints(Modifier.fillMaxSize().onKeyEvent {
            if (it.type != KeyEventType.KeyDown) false
            else if (it.key == Key.Escape) {
                handlers.lastOrNull()?.invoke() ?: back()
                true
            } else if (it.key == Key.Comma && (it.isCtrlPressed || it.isMetaPressed)) {
                close()
                true
            } else false
        }.focusRequester(focus).focusable()) {
            val wide = maxWidth > 760.dp
            val mode = setup
            val showNavigation = wide || (page == null && !preferences && mode == null)
            Row(Modifier.fillMaxSize()) {
                if (showNavigation) {
                    val colors = MaterialTheme.colorScheme
                    Column((if (wide) Modifier.width(220.dp) else Modifier.fillMaxWidth())
                        .fillMaxHeight().background(colors.surfaceVariant)) {
                        WorkspaceHeader(leading = true) {
                            if (!wide) {
                                ActionIcon(ChatControl.Back, stringResource(Res.string.mobile_back), !state.publishing, ::close)
                                Text(stringResource(Res.string.nav_settings), Modifier.padding(start = 8.dp),
                                    style = MaterialTheme.typography.titleSmall)
                            }
                        }
                        Column(Modifier.verticalScroll(navigationScroll).padding(8.dp)) {
                            SettingsNavigation(wide, stack.firstOrNull()?.tool, mode, !state.publishing,
                                select = { tool ->
                                    setup = null
                                    stack.clear()
                                    preferences = !wide && tool == null
                                    if (tool != null) stack.add(ToolPage(tool))
                                }, realtime = { setup = SetupMode.Realtime })
                        }
                    }
                }
                if (wide || !showNavigation) {
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        WorkspaceHeader(leading = !wide) {
                            val root = wide && stack.size <= 1 && mode == null
                            ActionIcon(ChatControl.Back, stringResource(Res.string.mobile_back), !state.publishing,
                                if (root) ::close else ::back)
                            val title = when (mode) {
                                SetupMode.Realtime -> Res.string.live_model
                                SetupMode.Model, SetupMode.Workspace -> Res.string.settings_models
                                null -> page?.tool?.title ?: Res.string.settings_preferences
                            }
                            Text(stringResource(title), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleSmall)
                        }
                        Box(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                            when {
                                mode != null -> NativeSetup(api, mode, onBusy = { state.publishing = it }) { id ->
                                    if (mode == SetupMode.Realtime) host.saveRealtimeModel?.invoke(id)
                                    state.publishing = false
                                    setup = null
                                    state.refresh()
                                }
                                page != null -> key(page) {
                                    WorkspaceToolPage(api, page, ::back, { stack.add(ToolPage(it)) },
                                        addModel = { setup = SetupMode.Model }, onThread = onThread, showHeader = false)
                                }
                                else -> WorkspaceSettings(api, state.api.endpointLabel, state.appearance,
                                    { state.appearance = it; host.appearanceChanged?.invoke(it) }, settingsScroll,
                                    sendPreference = {
                                        if (keyboardSend) Row(
                                            Modifier.fillMaxWidth().toggleable(state.enterToSend, role = Role.Switch) { state.enterToSend = it }
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Text(stringResource(Res.string.enter_to_send), Modifier.weight(1f))
                                            WorkspaceSwitch(state.enterToSend, onCheckedChange = null)
                                        }
                                    },
                                    openWeb = { close(); state.openWorkspace() },
                                    leave = { close(); host.leave?.invoke() })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavigation(
    wide: Boolean, current: WorkspaceTool?, setup: SetupMode?, enabled: Boolean,
    select: (WorkspaceTool?) -> Unit, realtime: () -> Unit,
) {
    val desktop = LocalDesktopUi.current
    @Composable
    fun heading(label: StringResource) {
        Text(stringResource(label), Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
    @Composable
    fun entry(tool: WorkspaceTool?, icon: ChatControl, addRealtime: Boolean = false) {
        val active = wide && if (setup == SetupMode.Realtime) addRealtime else !addRealtime && current == tool
        val colors = MaterialTheme.colorScheme
        val label = if (addRealtime) Res.string.live_add else tool?.title ?: Res.string.settings_preferences
        Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).semantics { selected = active }
            .background(if (active) colors.primaryContainer else colors.surfaceVariant, RoundedCornerShape(8.dp))
            .rowAction(enabled && (!active || setup == SetupMode.Model)) {
                if (addRealtime) realtime() else select(tool)
            }.heightIn(min = if (desktop) 30.dp else 48.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ControlIcon(icon, size = if (desktop) 16.dp else 18.dp)
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontSize = if (desktop) 13.sp else 14.sp)
            if (!wide) ControlIcon(ChatControl.Right, colors.onSurfaceVariant)
        }
    }
    heading(Res.string.settings_personal)
    entry(null, ChatControl.Settings)
    if (LocalWorkspaceHost.current.notifications != null) entry(WorkspaceTool.Notifications, ChatControl.Inbox)
    heading(Res.string.settings_workspace)
    entry(WorkspaceTool.Defaults, ChatControl.Settings)
    entry(WorkspaceTool.Memory, ChatControl.Memory)
    heading(Res.string.settings_resources)
    entry(WorkspaceTool.Agents, ChatControl.Agent)
    entry(WorkspaceTool.Models, ChatControl.Model)
    if (LocalWorkspaceHost.current.saveRealtimeModel != null) entry(null, ChatControl.Plus, true)
    entry(WorkspaceTool.Accounts, ChatControl.Key)
    entry(WorkspaceTool.Mcp, ChatControl.Plug)
    entry(WorkspaceTool.Environments, ChatControl.Terminal)
    heading(Res.string.workspace_extensions)
    entry(WorkspaceTool.Skills, ChatControl.Fast)
    entry(WorkspaceTool.Projects, ChatControl.Folder)
    entry(WorkspaceTool.Files, ChatControl.Draft)
    entry(WorkspaceTool.Shares, ChatControl.Link)
    heading(Res.string.workspace_activity)
    entry(WorkspaceTool.Usage, ChatControl.Usage)
}
