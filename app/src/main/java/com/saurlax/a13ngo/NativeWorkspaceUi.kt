package com.saurlax.a13ngo

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Date

internal enum class WorkspaceSection(@param:StringRes val label: Int) {
    Search(R.string.nav_search),
    Inbox(R.string.nav_inbox),
    Schedules(R.string.nav_schedules),
    Mobile(R.string.nav_mobile),
    Settings(R.string.nav_settings),
}

internal enum class NativeAppearance(@param:StringRes val label: Int) {
    System(R.string.appearance_system),
    Light(R.string.appearance_light),
    Dark(R.string.appearance_dark),
}

@Composable
internal fun WorkspaceQuickLinks(
    open: (WorkspaceSection) -> Unit,
    mobile: (() -> Unit)?,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)) {
        Shortcut(ShortcutIcon.Search, R.string.nav_search, Modifier.weight(1f)) { open(WorkspaceSection.Search) }
        Shortcut(ShortcutIcon.Inbox, R.string.nav_inbox, Modifier.weight(1f)) { open(WorkspaceSection.Inbox) }
        Shortcut(ShortcutIcon.Calendar, R.string.nav_plans, Modifier.weight(1f)) { open(WorkspaceSection.Schedules) }
        if (mobile != null) Shortcut(ShortcutIcon.Phone, R.string.nav_mobile, Modifier.weight(1f), mobile)
        Shortcut(ShortcutIcon.Settings, R.string.nav_settings, Modifier.weight(1f)) { open(WorkspaceSection.Settings) }
    }
}

@Composable
private fun Shortcut(icon: ShortcutIcon, @StringRes label: Int, modifier: Modifier, open: () -> Unit) {
    Surface(onClick = open, modifier = modifier, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ShortcutGlyph(icon)
            Text(stringResource(label), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun NativeWorkspacePage(
    section: WorkspaceSection,
    api: ChatApi,
    workspaceLabel: String,
    appearance: NativeAppearance,
    onAppearanceChange: (NativeAppearance) -> Unit,
    onBack: () -> Unit,
    onThread: (ChatThread) -> Unit,
    openWeb: (String) -> Unit,
    leave: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        GoHeader(section.label, onBack)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f)) {
            when (section) {
                WorkspaceSection.Search -> WorkspaceSearch(api, onThread)
                WorkspaceSection.Inbox -> WorkspaceInbox(api, onThread)
                WorkspaceSection.Schedules -> WorkspaceSchedules(api, openWeb)
                WorkspaceSection.Mobile -> NativeMobilePage(api) { openWeb("/settings/models") }
                WorkspaceSection.Settings -> WorkspaceSettings(api, workspaceLabel, appearance, onAppearanceChange, openWeb, leave)
            }
        }
    }
}

@Composable
private fun WorkspaceSearch(api: ChatApi, onThread: (ChatThread) -> Unit) {
    var input by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val query = input.trim()
    val state = remember(api, query) {
        WorkspaceItems { cursor ->
            val page = api.threads(cursor, query.ifEmpty { null })
            WorkspacePage(page.threads, page.older)
        }
    }
    LaunchedEffect(Unit) { requester.requestFocus() }
    LaunchedEffect(state) {
        if (query.isNotEmpty()) delay(260)
        state.load()
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).focusRequester(requester),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            shape = RoundedCornerShape(16.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        WorkspaceList(state, if (query.isEmpty()) R.string.chat_history_empty else R.string.search_empty) {
            items(state.items.distinctBy { it.id }, key = { it.id }) { thread ->
                WorkspaceRow(thread.title ?: stringResource(R.string.chat_new), onClick = { onThread(thread) })
            }
        }
    }
}

@Composable
private fun WorkspaceInbox(api: ChatApi, onThread: (ChatThread) -> Unit) {
    var done by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<InboxEntry?>(null) }
    val scope = rememberCoroutineScope()
    val state = remember(api, done) { WorkspaceItems { api.inbox(done, it) } }
    LaunchedEffect(state) { state.load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !done, onClick = { done = false }, label = { Text(stringResource(R.string.inbox_open)) })
            FilterChip(selected = done, onClick = { done = true }, label = { Text(stringResource(R.string.inbox_done)) })
        }
        WorkspaceList(state, if (done) R.string.inbox_done_empty else R.string.inbox_empty) {
            items(state.items.distinctBy { it.id }, key = { it.id }) { entry ->
                WorkspaceRow(
                    entry.title,
                    description = entry.message,
                    emphasized = entry.unread && !done,
                    onClick = {
                        opened = entry
                        if (entry.unread) scope.launch { state.mutate { api.updateInbox(entry.id, read = true) } }
                    },
                    action = {
                        TextButton(
                            enabled = !state.busy,
                            onClick = { scope.launch { state.mutate { api.updateInbox(entry.id, !done) } } },
                        ) {
                            Text(stringResource(if (done) R.string.inbox_reopen else R.string.inbox_mark_done))
                        }
                    },
                )
            }
        }
    }
    opened?.let { entry ->
        AlertDialog(
            onDismissRequest = { opened = null },
            title = { Text(entry.title) },
            text = { Text(entry.message, Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) },
            dismissButton = {
                TextButton(onClick = { opened = null }) { Text(stringResource(R.string.inbox_close)) }
            },
            confirmButton = {
                TextButton(onClick = { onThread(entry.thread) }) { Text(stringResource(R.string.inbox_open_thread)) }
            },
        )
    }
}

@Composable
private fun WorkspaceSchedules(api: ChatApi, openWeb: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember(api) { WorkspaceItems(api::schedules) }
    LaunchedEffect(state) { state.load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { openWeb("/schedules") }) { Text(stringResource(R.string.schedule_manage)) }
        }
        WorkspaceList(state, R.string.schedule_empty) {
            items(state.items.distinctBy { it.id }, key = { it.id }) { entry ->
                val status = when (entry.status) {
                    "enabled" -> stringResource(R.string.schedule_enabled)
                    "paused" -> stringResource(R.string.schedule_paused)
                    "completed" -> stringResource(R.string.schedule_completed)
                    else -> entry.status
                }
                val next = entry.nextAt?.let { stringResource(R.string.schedule_next, scheduleTime(it)) }
                WorkspaceRow(
                    entry.name,
                    description = listOfNotNull(status, next, entry.prompt.takeIf(String::isNotBlank)).joinToString("\n"),
                    onClick = { openWeb(entry.webPath()) },
                    action = {
                        if (entry.status == "enabled" || entry.status == "paused") {
                            val enabled = entry.status == "enabled"
                            TextButton(
                                enabled = !state.busy,
                                onClick = { scope.launch { state.mutate { api.setScheduleEnabled(entry, !enabled) } } },
                            ) {
                                Text(stringResource(if (enabled) R.string.schedule_pause else R.string.schedule_resume))
                            }
                        }
                    },
                )
            }
        }
    }
}

private fun scheduleTime(value: String): String = try {
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date.from(Instant.parse(value)))
} catch (_: DateTimeParseException) {
    value
}

@Composable
private fun WorkspaceSettings(
    api: ChatApi,
    workspaceLabel: String,
    appearance: NativeAppearance,
    onAppearanceChange: (NativeAppearance) -> Unit,
    openWeb: (String) -> Unit,
    leave: () -> Unit,
) {
    var version by remember(api) { mutableStateOf<String?>(null) }
    var versionIssue by remember(api) { mutableStateOf<ChatIssue?>(null) }
    var refreshVersion by remember(api) { mutableIntStateOf(0) }
    var checkingVersion by remember(api) { mutableStateOf(true) }
    LaunchedEffect(api, refreshVersion) {
        checkingVersion = true
        versionIssue = null
        try {
            chatRequest({ versionIssue = it }) { version = api.version() }
        } finally {
            checkingVersion = false
        }
    }
    RefreshPanel(
        refreshing = checkingVersion && refreshVersion != 0,
        onRefresh = { if (!checkingVersion) refreshVersion++ },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
            SettingsHeading(R.string.settings_appearance)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.selectableGroup()) {
                    NativeAppearance.entries.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().selectable(option == appearance, role = Role.RadioButton) {
                                onAppearanceChange(option)
                            }.padding(horizontal = 16.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == appearance, onClick = null)
                            Text(stringResource(option.label), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            SettingsHeading(R.string.settings_workspace)
            Text(workspaceLabel, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
            version?.let {
                Text(stringResource(R.string.settings_version, it), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            versionIssue?.let { ChatIssueText(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
            TextButton(onClick = leave) { Text(stringResource(R.string.chat_leave)) }
            SettingsHeading(R.string.settings_harness_web)
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                Column {
                    harnessSettings.forEachIndexed { index, (label, path) ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        Row(
                            Modifier.fillMaxWidth().clickable { openWeb(path) }.padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            ShortcutGlyph(ShortcutIcon.Chevron)
                        }
                    }
                }
            }
        }
    }
}

private val harnessSettings = listOf(
    R.string.settings_models to "/settings/models",
    R.string.settings_agents to "/settings/agents",
    R.string.settings_projects to "/projects",
    R.string.settings_accounts to "/settings/accounts",
    R.string.settings_environments to "/settings/environments",
    R.string.settings_notifications to "/settings/notifications",
)

@Composable
private fun SettingsHeading(@StringRes title: Int) {
    Text(stringResource(title), Modifier.padding(start = 12.dp, top = 14.dp, bottom = 9.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WorkspaceRow(
    title: String,
    description: String? = null,
    emphasized: Boolean = false,
    action: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal)
                if (!description.isNullOrBlank()) {
                    Text(description, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            action()
        }
    }
}

@Composable
private fun <T> WorkspaceList(state: WorkspaceItems<T>, @StringRes empty: Int, content: LazyListScope.() -> Unit) {
    val scope = rememberCoroutineScope()
    RefreshPanel(state.refreshing, { scope.launch { state.pullToRefresh() } }, Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
            item {
                val issue = state.issue
                when {
                    state.loading && !state.refreshing -> Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                    issue != null -> Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChatIssueText(issue, Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { state.refresh() } }) { Text(stringResource(R.string.retry)) }
                    }
                    state.next != null && !state.loading -> TextButton(onClick = { scope.launch { state.load() } }) {
                        Text(stringResource(R.string.workspace_load_more))
                    }
                    state.items.isEmpty() && !state.loading -> Text(stringResource(empty), Modifier.padding(12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private enum class ShortcutIcon { Search, Inbox, Calendar, Phone, Settings, Chevron }

@Composable
private fun ShortcutGlyph(icon: ShortcutIcon) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(20.dp)) {
        val unit = size.width / 24f
        val stroke = Stroke(1.6f * unit)
        fun pt(x: Int, y: Int) = Offset(x * unit, y * unit)
        fun line(x: Int, y: Int, a: Int, b: Int) =
            drawLine(color, pt(x, y), pt(a, b), stroke.width, StrokeCap.Round)
        fun rect(x: Int, y: Int, w: Int, h: Int) =
            drawRoundRect(color, pt(x, y), Size(w * unit, h * unit), CornerRadius(2.5f * unit), style = stroke)
        when (icon) {
            ShortcutIcon.Search -> {
                drawCircle(color, 6 * unit, pt(10, 10), style = stroke)
                line(15, 15, 20, 20)
            }
            ShortcutIcon.Inbox -> {
                rect(3, 5, 18, 14)
                line(3, 12, 8, 12); line(8, 12, 10, 15); line(10, 15, 14, 15)
                line(14, 15, 16, 12); line(16, 12, 21, 12)
            }
            ShortcutIcon.Calendar -> {
                rect(4, 6, 16, 15)
                line(4, 10, 20, 10); line(8, 3, 8, 7); line(16, 3, 16, 7)
                line(8, 15, 12, 15)
            }
            ShortcutIcon.Phone -> {
                rect(6, 3, 12, 18)
                line(10, 18, 14, 18)
            }
            ShortcutIcon.Chevron -> {
                line(9, 6, 15, 12)
                line(15, 12, 9, 18)
            }
            ShortcutIcon.Settings -> {
                line(4, 6, 20, 6); line(4, 12, 20, 12); line(4, 18, 20, 18)
                line(9, 4, 9, 8); line(15, 10, 15, 14); line(10, 16, 10, 20)
            }
        }
    }
}
