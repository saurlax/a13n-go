package com.saurlax.a13ngo

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val chatLight = lightColorScheme(
    primary = Color(0xFF5143B1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEBE7FC),
    onPrimaryContainer = Color(0xFF29204F),
    background = Color.White,
    surface = Color.White,
    onSurface = Color(0xFF24212C),
    surfaceVariant = Color(0xFFF0EEF3),
    onSurfaceVariant = Color(0xFF615B6F),
    outlineVariant = Color(0xFFDFDCE5),
)

private val chatDark = darkColorScheme(
    primary = Color(0xFFCDC1FF),
    onPrimary = Color(0xFF342669),
    primaryContainer = Color(0xFF382D59),
    onPrimaryContainer = Color(0xFFF1EBFF),
    background = Color(0xFF19171F),
    surface = Color(0xFF211F2A),
    onSurface = Color(0xFFF0EDF6),
    surfaceVariant = Color(0xFF302C3A),
    onSurfaceVariant = Color(0xFFC9C2D5),
    outlineVariant = Color(0xFF494355),
)

internal fun nativeChatBackground(dark: Boolean): Color =
    if (dark) chatDark.background else chatLight.background

@Composable
internal fun NativeChat(
    api: ChatApi,
    state: NativeChatState,
    local: Boolean,
    workspaceLabel: String,
    dark: Boolean,
    appearance: NativeAppearance,
    onAppearanceChange: (NativeAppearance) -> Unit,
    openWeb: (String?) -> Unit,
    leave: () -> Unit,
) {
    var setup by remember { mutableStateOf<ChatSetup?>(null) }
    val setupNeeded = setup?.needed
    var setupIssue by remember { mutableStateOf<ChatIssue?>(null) }
    var setupAttempt by remember { mutableIntStateOf(0) }
    var refreshingSetup by remember { mutableStateOf(false) }
    var catalog by remember(api) { mutableStateOf<ChatModelCatalog?>(null) }
    var modelsIssue by remember(api) { mutableStateOf<ChatIssue?>(null) }
    var modelAttempt by remember(api) { mutableIntStateOf(0) }
    var showModels by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val thread = state.selected
    LaunchedEffect(api, setupAttempt) {
        try {
            chatRequest({ setupIssue = it }) { setup = api.setup(rediscover = setupAttempt > 0) }
        } finally {
            refreshingSetup = false
        }
    }
    val refreshSetup = {
        if (!refreshingSetup) {
            refreshingSetup = true
            setupIssue = null
            setupAttempt++
        }
    }
    LaunchedEffect(api, setupNeeded == false, modelAttempt) {
        if (setupNeeded != true) {
            modelsIssue = null
            chatRequest({ modelsIssue = it }) { catalog = api.chatModels() }
        }
    }
    LaunchedEffect(api, thread?.id, state.refresh, state.writing, state.changingModel, setupNeeded) {
        if (thread != null && !state.writing && !state.changingModel && setupNeeded == false) state.read(api, thread.id)
    }
    val configuration = state.details?.modelConfiguration
    val agentId = if (thread == null) setup?.defaultAgentId else configuration?.agentId
    val defaultModelId = agentId?.let { catalog?.agentDefaults?.get(it) }
    val selectedModelId = if (thread == null) state.draftModelId else configuration?.modelId
    val choices = catalog?.models.orEmpty()
    val defaultModel = choices.firstOrNull { it.id == defaultModelId }
    val currentModelId = selectedModelId ?: defaultModelId
    val currentModel = choices.firstOrNull { it.id == currentModelId }
    val modelLabel = currentModel?.name ?: state.details?.model
        ?: selectedModelId ?: stringResource(R.string.chat_model_default)
    val supportsModelPicker = if (thread == null) agentId !in catalog?.externalAgents.orEmpty()
        else configuration?.let { it.canChange && it.version > 0 } == true
    val canPickModel = supportsModelPicker && !state.writing && !state.changingModel && !state.running
    val openThreadInWeb = { openWeb(thread?.webPath()) }
    val openMobile: (() -> Unit)? = if (local) ({ state.section = WorkspaceSection.Mobile }) else null
    val section = state.section
    val settingsScroll = rememberScrollState()
    BackHandler(enabled = section != null) { state.section = null }

    MaterialTheme(colorScheme = if (dark) chatDark else chatLight) {
        var pages by remember(api, state.navigationRevision) { mutableStateOf(emptyList<ToolPage>()) }
        var editor by remember(api, state.navigationRevision) { mutableStateOf<SetupMode?>(null) }
        val openTool: (WorkspaceTool) -> Unit = { pages = pages + ToolPage(it) }
        var pendingThread by remember(api, state.navigationRevision) { mutableStateOf<ChatThread?>(null) }
        val openThread: (ChatThread) -> Unit = { destination ->
            if (state.hasDraft && destination.id != state.selected?.id) {
                pendingThread = destination
            } else {
                state.select(destination)
                state.retry()
            }
        }
        pendingThread?.let { destination ->
            AlertDialog(
                onDismissRequest = { pendingThread = null },
                title = { Text(stringResource(R.string.discard_for_thread)) },
                text = { Text(destination.title ?: destination.id) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingThread = null
                        state.select(destination)
                        state.retry()
                    }) { Text(stringResource(R.string.inbox_open_thread)) }
                },
                dismissButton = { TextButton(onClick = { pendingThread = null }) { Text(stringResource(android.R.string.cancel)) } },
            )
        }
        val mode = editor
        if (mode != null) {
            val close = { if (!state.publishingSetup) editor = null }
            BackHandler(onBack = close)
            val context = androidx.compose.ui.platform.LocalContext.current
            Surface(Modifier.fillMaxSize()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    GoHeader(if (mode == SetupMode.Realtime) R.string.live_model else R.string.settings_models, close)
                    Box(Modifier.widthIn(max = 640.dp).weight(1f)) {
                        NativeSetup(api, mode, onBusy = { state.publishingSetup = it }) { id ->
                            if (mode == SetupMode.Realtime) {
                                context.getSharedPreferences("live_mobile", android.content.Context.MODE_PRIVATE)
                                    .edit().putString("model_id", id).apply()
                            }
                            modelAttempt++
                            editor = null
                        }
                    }
                }
            }
            return@MaterialTheme
        }
        val page = pages.lastOrNull()
        if (page != null) {
            val back: () -> Unit = {
                pages = pages.dropLast(1)
                when (page.tool) {
                    WorkspaceTool.Defaults, WorkspaceTool.Models, WorkspaceTool.Agents, WorkspaceTool.Accounts -> {
                        refreshSetup()
                        modelAttempt++
                    }
                    WorkspaceTool.Details -> state.retry()
                    else -> Unit
                }
            }
            BackHandler(onBack = back)
            key(page) {
                WorkspaceToolPage(api, page, back, openTool, addModel = { editor = SetupMode.Model }) {
                    pages = emptyList()
                    if (page.tool == WorkspaceTool.NewChat && state.selected == null) state.bindNewThread(it)
                    else openThread(it)
                }
            }
            return@MaterialTheme
        }
        ConversationDrawer(
            api, state, openMobile = openMobile,
            openPage = { pages = listOf(it) },
            swipeToOpen = section == null && thread == null && !state.writing && !state.publishingSetup,
        ) { openDrawer ->
            if (section != null) {
                NativeWorkspacePage(
                    section, api, workspaceLabel, appearance, onAppearanceChange,
                    settingsScroll = settingsScroll,
                    onBack = { state.section = null },
                    onThread = openThread,
                    openWeb = openThreadInWeb,
                    openTool = openTool,
                    addRealtime = if (local) ({ editor = SetupMode.Realtime }) else null,
                    leave = leave,
                )
            } else Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    ChatHeader(
                        title = state.details?.thread?.title ?: thread?.title ?: stringResource(R.string.app_name),
                        subtitle = state.details?.model ?: stringResource(
                            if (local) R.string.chat_on_phone else R.string.chat_remote_workspace,
                        ),
                        enabled = !state.writing && !state.changingModel && !state.publishingSetup,
                        showHistory = {
                            focus.clearFocus()
                            openDrawer()
                        },
                        newChat = { state.select(null) },
                        thread = thread,
                        openPage = { pages = listOf(it) },
                        openWeb = openThreadInWeb,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(
                        Modifier.weight(1f).widthIn(max = 680.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val issue = setupIssue
                        if (issue != null || setupNeeded != false) {
                            RefreshPanel(refreshingSetup, { if (!state.publishingSetup) refreshSetup() }, Modifier.fillMaxSize()) {
                                when {
                                    issue != null -> ChatLanding(R.string.chat_load_failed, issue = issue) {
                                        OutlinedButton(onClick = refreshSetup) { Text(stringResource(R.string.retry)) }
                                        TextButton(onClick = openThreadInWeb) { Text(stringResource(R.string.chat_open_web)) }
                                    }
                                    setupNeeded == true -> NativeSetup(
                                        api = api,
                                        onBusy = { state.publishingSetup = it },
                                        onComplete = { refreshSetup() },
                                    )
                                    else -> AnimatedGoLogo(Modifier.align(Alignment.Center).size(62.dp))
                                }
                            }
                        } else {
                            RefreshPanel(
                                refreshing = refreshingSetup || state.refreshing,
                                onRefresh = if (thread == null) refreshSetup else state::refreshConversation,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            ) {
                                when {
                                    state.messages.isNotEmpty() || state.older != null || state.running -> key(thread?.id) {
                                        ChatMessages(state, api) { scope.launch { state.loadOlder(api) } }
                                    }
                                    state.readIssue != null -> Box(
                                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                    )
                                    thread != null && state.details == null -> AnimatedGoLogo(
                                        Modifier.align(Alignment.Center).size(52.dp),
                                    )
                                    else -> ChatLanding(
                                        R.string.chat_welcome,
                                        R.string.chat_welcome_hint,
                                        suggestions = if (local) listOf(
                                            "📱 Check my phone screen" to "Check what is currently on my phone.",
                                            "🐍 Test Python env" to "Run uname -sm, pwd, and python --version.",
                                            "📂 List files" to "List the files in my current workspace.",
                                            "⚡ Open Clock" to "Open Clock and switch to Stopwatch.",
                                        ) else listOf(
                                            "📂 List files" to "List the files in this workspace.",
                                            "🔍 Git status" to "Check git status and recent commits.",
                                            "🧪 Run tests" to "Inspect this project and run its tests.",
                                        ),
                                        onSuggest = { prompt ->
                                            state.draft = prompt
                                        },
                                    )
                                }
                            }
                            ChatFeedback(state, api)
                            ChatComposer(
                                state = state,
                                api = api,
                                draft = state.draft,
                                onDraft = { state.draft = it },
                                running = state.running,
                                enabled = !state.writing && state.readIssue == null,
                                canSend = state.canSend && !state.changingModel,
                                modelLabel = modelLabel,
                                modelRoute = currentModel?.route,
                                canPickModel = canPickModel,
                                pickModel = {
                                    focus.clearFocus()
                                    showModels = true
                                    modelAttempt++
                                },
                                canCancel = state.cancelReceipt != null,
                                send = {
                                    focus.clearFocus()
                                    scope.launch { state.send(api) }
                                },
                                cancel = { scope.launch { state.cancel(api) } },
                            )
                        }
                    }
                }
            }
        }
        if (showModels) ChatModelPicker(
            models = catalog?.models,
            issue = modelsIssue,
            selectedId = selectedModelId,
            defaultModel = defaultModel,
            onDismiss = { showModels = false },
            retry = { modelAttempt++ },
            openSettings = {
                showModels = false
                openTool(WorkspaceTool.Models)
            },
            onChoose = { id ->
                showModels = false
                scope.launch { state.chooseModel(api, id) }
            },
        )
    }
}

@Composable
private fun ChatHeader(
    title: String,
    subtitle: String,
    enabled: Boolean,
    showHistory: () -> Unit,
    newChat: () -> Unit,
    thread: ChatThread?,
    openPage: (ToolPage) -> Unit,
    openWeb: () -> Unit,
) {
    val switchToWeb by rememberUpdatedState(openWeb)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChatIconButton(ChatIcon.History, R.string.chat_history, enabled, showHistory)
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp)
                .pointerInput(enabled) {
                    if (enabled) detectTapGestures(onDoubleTap = { switchToWeb() })
                }
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ChatIconButton(ChatIcon.New, R.string.chat_new, enabled, newChat)
        Box {
            var expanded by remember { mutableStateOf(false) }
            val label = stringResource(R.string.workspace_actions)
            IconButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.semantics { contentDescription = label }) {
                Text("⋮", style = MaterialTheme.typography.headlineSmall)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                val tools = if (thread == null) listOf(WorkspaceTool.NewChat, WorkspaceTool.Files)
                    else listOf(WorkspaceTool.Details, WorkspaceTool.Files, WorkspaceTool.Shares, WorkspaceTool.NewChat)
                tools.forEach { tool ->
                    DropdownMenuItem(text = { Text(stringResource(tool.title)) }, onClick = {
                        expanded = false
                        openPage(ToolPage(tool, if (tool == WorkspaceTool.NewChat) null else thread))
                    })
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.chat_open_web)) }, onClick = {
                    expanded = false
                    openWeb()
                })
            }
        }
    }
}

@Composable
private fun ChatLanding(
    title: Int,
    description: Int? = null,
    issue: ChatIssue? = null,
    suggestions: List<Pair<String, String>> = emptyList(),
    onSuggest: ((String) -> Unit)? = null,
    action: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(62.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(21.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.a13n_logo), contentDescription = null, Modifier.size(54.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center)
        if (description != null) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(description), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (issue != null) {
            Spacer(Modifier.height(8.dp))
            ChatIssueText(issue)
        }
        if (suggestions.isNotEmpty() && onSuggest != null) {
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                suggestions.forEach { (label, prompt) ->
                    OutlinedButton(
                        onClick = { onSuggest(prompt) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        action()
    }
}

@Composable
private fun ChatMessages(state: NativeChatState, api: ChatApi, loadOlder: () -> Unit) {
    val id = state.selected?.id
    val running = state.running
    var live by remember(api, id, running) { mutableStateOf(emptyList<ChatMessage>()) }
    LaunchedEffect(api, id, running) {
        if (id != null && running) api.liveChat(id).collect { live = it }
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
    LazyColumn(
        Modifier.fillMaxSize(),
        reverseLayout = true,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Top),
    ) {
        items(rows, key = { it.key }) { message ->
            ChatTranscriptRow(message, api, active = state.running)
        }
        if (state.older != null) item {
            TextButton(onClick = loadOlder, enabled = !state.loadingOlder) {
                Text(stringResource(if (state.loadingOlder) R.string.chat_loading else R.string.chat_earlier))
            }
        }
    }
}

@Composable
private fun ChatFeedback(state: NativeChatState, api: ChatApi) {
    val readIssue = state.readIssue
    val actionIssue = state.actionIssue
    val operation = state.operation
    val needsInput = state.details?.awaitingInput == true || operation?.status == "suspended"
    val failed = operation?.failure ?: if (operation?.status == "failed") stringResource(R.string.chat_run_failed) else null
    if (readIssue == null && actionIssue == null && !state.running && !state.writing &&
        !needsInput && failed == null && !state.acknowledgementFailed
    ) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            readIssue != null -> {
                ChatIssueText(readIssue, Modifier.weight(1f))
                TextButton(onClick = state::retry) { Text(stringResource(R.string.retry)) }
            }
            needsInput -> state.selected?.let { thread ->
                key(thread.id) { ChatDecisions(api, thread.id, state::decisionsResolved) }
            }
            actionIssue != null -> ChatIssueText(actionIssue)
            state.running || state.writing -> {
                val status = stringResource(if (state.running) R.string.chat_working else R.string.chat_sending)
                Box(Modifier.size(26.dp).semantics {
                    contentDescription = status
                    liveRegion = LiveRegionMode.Polite
                }) {
                    AnimatedGoLogo(Modifier.fillMaxSize())
                }
                Text(
                    if (state.running) "🤔 $status" else "📤 $status",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            failed != null -> Text("⚠️ $failed", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            state.acknowledgementFailed -> ChatIssueText(ChatIssue(R.string.chat_acknowledge_failed))
        }
    }
}

private val composerEmojis = listOf(
    "👍", "🚀", "🤔", "⚡", "🎙️", "📱", "🔥", "✅",
    "❤️", "😂", "🙏", "👀", "🐛", "✨", "🎉", "⚠️",
)

@Composable
private fun ChatComposer(
    state: NativeChatState,
    api: ChatApi,
    draft: String,
    onDraft: (String) -> Unit,
    running: Boolean,
    enabled: Boolean,
    canSend: Boolean,
    modelLabel: String,
    modelRoute: String?,
    canPickModel: Boolean,
    pickModel: () -> Unit,
    canCancel: Boolean,
    send: () -> Unit,
    cancel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    val placeholder = stringResource(R.string.chat_message)
    var showEmojiPicker by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            .background(colors.surface, shape).border(1.dp, colors.outlineVariant, shape)
            .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 4.dp),
    ) {
        AttachmentPreviews(state, api)
        BasicTextField(
            value = draft,
            onValueChange = onDraft,
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)
                .semantics { contentDescription = placeholder },
            enabled = enabled,
            maxLines = 5,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                Box {
                    if (draft.isEmpty()) Text(placeholder, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge)
                    field()
                }
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AttachmentPicker(state, enabled)
            Box {
                IconButton(
                    onClick = { showEmojiPicker = !showEmojiPicker },
                    enabled = enabled,
                    modifier = Modifier.size(40.dp),
                ) {
                    Text("😊", style = MaterialTheme.typography.titleMedium)
                }
                DropdownMenu(expanded = showEmojiPicker, onDismissRequest = { showEmojiPicker = false }) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        composerEmojis.chunked(4).forEach { rowEmojis ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                rowEmojis.forEach { emoji ->
                                    TextButton(
                                        onClick = {
                                            onDraft(draft + emoji)
                                            showEmojiPicker = false
                                        },
                                        modifier = Modifier.size(42.dp),
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        Text(emoji, style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val pickerLabel = stringResource(R.string.chat_choose_model)
                TextButton(
                    onClick = pickModel,
                    enabled = canPickModel,
                    modifier = Modifier.semantics { contentDescription = pickerLabel },
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
                ) {
                    ChatModelIcon(modelRoute, modelLabel, 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(modelLabel, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge)
                    if (canPickModel) ChatGlyph(ChatIcon.ChevronDown, LocalContentColor.current)
                }
            }
            val buttonLabel = stringResource(if (running) R.string.chat_stop else R.string.chat_send)
            val actionEnabled = enabled && if (running) canCancel else canSend && state.hasContent
            IconButton(
                onClick = if (running) cancel else send,
                modifier = Modifier.size(48.dp).semantics { contentDescription = buttonLabel },
                enabled = actionEnabled,
            ) {
                Box(
                    Modifier.size(32.dp)
                        .background(if (actionEnabled) colors.primary else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    ChatGlyph(
                        if (running) ChatIcon.Stop else ChatIcon.Send,
                        if (actionEnabled) colors.onPrimary else colors.onSurfaceVariant.copy(alpha = 0.54f),
                        glyphSize = 19.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationDrawer(
    api: ChatApi,
    state: NativeChatState,
    openMobile: (() -> Unit)?,
    openPage: (ToolPage) -> Unit,
    swipeToOpen: Boolean,
    content: @Composable (openDrawer: () -> Unit) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("conversation_display", Context.MODE_PRIVATE) }
    var grouping by remember(preferences) {
        val stored = preferences.getString("grouping", null)
        mutableStateOf(HistoryGrouping.entries.firstOrNull { it.name == stored } ?: HistoryGrouping.Projects)
    }
    var metadata by remember(preferences) {
        val stored = preferences.getStringSet("metadata", emptySet()).orEmpty()
        mutableStateOf(HistoryField.entries.filter { it.name in stored }.toSet())
    }
    var collapsedGroups by remember { mutableStateOf(emptySet<String>()) }
    val close: () -> Unit = { scope.launch { drawer.close() } }
    val order = remember(preferences) { HistoryOrder(preferences) }
    var task by remember(api) { mutableStateOf<HistoryTask?>(null) }
    var revision by remember(api) { mutableIntStateOf(0) }
    task?.let { current ->
        fun finish(refresh: Boolean = true) {
            task = null
            if (refresh) revision++
        }
        HistoryActionDialog(
            api, current,
            onUpdated = { updated ->
                when (current.action) {
                    HistoryAction.Rename -> state.updateTitle(updated)
                    HistoryAction.Fork -> {
                        state.select(updated)
                        close()
                    }
                    HistoryAction.Archive -> if (!current.row.archived && state.selected?.id == updated.id) state.select(null)
                    HistoryAction.Pin -> if (!current.row.pinned) collapsedGroups = collapsedGroups - "pinned"
                    else -> Unit
                }
                finish()
            },
            onRemoved = { ids ->
                if (state.selected?.id in ids) state.select(null)
                finish()
            },
            onClose = ::finish,
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(300.dp, maxWidth * 0.84f)
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen || swipeToOpen,
            scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f),
            drawerContent = {
                ModalDrawerSheet(
                    drawerState = drawer,
                    modifier = Modifier.width(width),
                    drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                    drawerContainerColor = MaterialTheme.colorScheme.surface,
                ) {
                    if (drawer.isOpen || drawer.targetValue == DrawerValue.Open) {
                        ChatHistory(
                            api, state.selected?.id, onClose = close,
                            order = order,
                            revision = revision,
                            onAction = { row, action ->
                                val tool = when (action) {
                                    HistoryAction.Worker -> WorkspaceTool.Worker
                                    HistoryAction.Share -> WorkspaceTool.Shares
                                    HistoryAction.Details -> WorkspaceTool.Details
                                    else -> null
                                }
                                if (tool != null) {
                                    close()
                                    openPage(ToolPage(tool, row.thread))
                                } else task = HistoryTask(row, action)
                            },
                            grouping = grouping,
                            groupBy = {
                                grouping = it
                                preferences.edit().putString("grouping", it.name).apply()
                            },
                            metadata = metadata,
                            toggleField = { field ->
                                metadata = if (field in metadata) metadata - field else metadata + field
                                preferences.edit().putStringSet("metadata", metadata.map { it.name }.toSet()).apply()
                            },
                            collapsedGroups = collapsedGroups,
                            toggleGroup = { id ->
                                collapsedGroups = if (id in collapsedGroups) collapsedGroups - id else collapsedGroups + id
                            },
                            onSection = {
                                close()
                                state.section = it
                            },
                            openMobile = openMobile?.let { launchMobile ->
                                {
                                    close()
                                    launchMobile()
                                }
                            },
                            onSelect = {
                                state.selectHistory(it)
                                close()
                            },
                        )
                    }
                }
            },
            content = { content { scope.launch { drawer.open() } } },
        )
    }
}

@Composable
private fun ChatHistory(
    api: ChatApi,
    selected: String?,
    onClose: () -> Unit,
    order: HistoryOrder,
    revision: Int,
    onAction: (HistoryThread, HistoryAction) -> Unit,
    grouping: HistoryGrouping,
    groupBy: (HistoryGrouping) -> Unit,
    metadata: Set<HistoryField>,
    toggleField: (HistoryField) -> Unit,
    collapsedGroups: Set<String>,
    toggleGroup: (String) -> Unit,
    onSection: (WorkspaceSection) -> Unit,
    openMobile: (() -> Unit)?,
    onSelect: (HistoryThread?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val history = remember(api) { WorkspaceItems(api::history) }
    LaunchedEffect(history, revision) { history.refresh() }
    val sections = remember(history.items, grouping, order.revision) {
        groupHistory(history.items, grouping).map { section ->
            if (grouping == HistoryGrouping.Projects && section.id != "pinned") {
                section.copy(threads = order.arrange(section))
            } else section
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.chat_history),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        ChatIconButton(ChatIcon.Close, R.string.chat_close_history, enabled = true, onClose)
    }
    FilledTonalButton(
        onClick = { onSelect(null) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        ChatGlyph(ChatIcon.New, LocalContentColor.current)
        Text(stringResource(R.string.chat_new), Modifier.padding(start = 8.dp))
    }
    WorkspaceQuickLinks(onSection, openMobile)
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
    HistoryDisplayMenu(grouping, groupBy, metadata, toggleField)
    history.issue?.let { issue ->
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            ChatIssueText(issue, Modifier.weight(1f))
            TextButton(onClick = { scope.launch { history.refresh() } }) { Text(stringResource(R.string.retry)) }
        }
    }
    RefreshPanel(history.refreshing, { scope.launch { history.pullToRefresh() } }, Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            sections.forEach { section ->
                val expanded = section.id !in collapsedGroups
                if (section.title != null || section.label != null) {
                    item(key = section.id) { HistoryHeading(section, expanded) { toggleGroup(section.id) } }
                }
                if (expanded) {
                    val rows = section.threads
                    itemsIndexed(rows, key = { _, row -> "thread:" + row.thread.id }) { index, row ->
                        val sortable = grouping == HistoryGrouping.Projects && !row.pinned
                        HistoryRow(
                            row, selected == row.thread.id, metadata,
                            enabled = !history.busy,
                            sortable = sortable,
                            canMoveUp = rows.getOrNull(index - 1)?.bucket == row.bucket,
                            canMoveDown = rows.getOrNull(index + 1)?.bucket == row.bucket,
                            onAction = { action ->
                                when (action) {
                                    HistoryAction.Up -> order.move(section.id, rows, index, -1)
                                    HistoryAction.Down -> order.move(section.id, rows, index, 1)
                                    else -> onAction(row, action)
                                }
                            },
                            open = { onSelect(row) },
                        )
                    }
                }
            }
            item {
                when {
                    history.loading && !history.refreshing -> Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                    history.issue != null -> Unit
                    history.next != null && !history.busy -> TextButton(onClick = { scope.launch { history.load() } }) { Text(stringResource(R.string.chat_more)) }
                    history.items.isEmpty() && !history.loading -> Text(
                        stringResource(R.string.chat_history_empty),
                        Modifier.padding(14.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ChatIssueText(issue: ChatIssue, modifier: Modifier = Modifier) {
    val text = if (issue.status == null) stringResource(issue.label)
    else stringResource(R.string.chat_http_error, issue.status)
    Text(text, modifier, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

private enum class ChatIcon { History, New, Close, ChevronDown, Send, Stop }

@Composable
private fun ChatIconButton(icon: ChatIcon, label: Int, enabled: Boolean, click: () -> Unit) {
    val description = stringResource(label)
    IconButton(onClick = click, enabled = enabled, modifier = Modifier.semantics { contentDescription = description }) {
        ChatGlyph(icon, MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ChatGlyph(icon: ChatIcon, color: Color, glyphSize: Dp = 22.dp) {
    Canvas(Modifier.size(glyphSize)) {
        val unit = size.width / 24f
        fun point(x: Int, y: Int) = Offset(x * unit, y * unit)
        fun line(x: Int, y: Int, endX: Int, endY: Int) =
            drawLine(color, point(x, y), point(endX, endY), 1.8f * unit, StrokeCap.Round)
        when (icon) {
            ChatIcon.History -> {
                line(4, 8, 20, 8)
                line(4, 15, 15, 15)
            }
            ChatIcon.New -> {
                drawRoundRect(color, point(4, 4), Size(16 * unit, 16 * unit), CornerRadius(4 * unit),
                    style = Stroke(1.6f * unit))
                line(8, 12, 16, 12)
                line(12, 8, 12, 16)
            }
            ChatIcon.Close -> {
                line(6, 6, 18, 18)
                line(18, 6, 6, 18)
            }
            ChatIcon.ChevronDown -> {
                line(8, 10, 12, 14)
                line(12, 14, 16, 10)
            }
            ChatIcon.Send -> {
                line(12, 19, 12, 5)
                line(6, 11, 12, 5)
                line(12, 5, 18, 11)
            }
            ChatIcon.Stop -> drawRoundRect(color, point(6, 6), Size(12 * unit, 12 * unit), CornerRadius(2 * unit))
        }
    }
}
