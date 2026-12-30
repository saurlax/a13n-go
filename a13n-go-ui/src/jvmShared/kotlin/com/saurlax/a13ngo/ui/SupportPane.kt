package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray

private enum class View(val title: StringResource, val hint: StringResource, val icon: ChatControl) {
    Files(Res.string.side_files, Res.string.side_files_hint, ChatControl.Folder),
    Changes(Res.string.side_changes, Res.string.side_changes_hint, ChatControl.Changes),
    Terminal(Res.string.side_terminal, Res.string.side_terminal_hint, ChatControl.Terminal),
    Browser(Res.string.side_browser, Res.string.side_browser_hint, ChatControl.Browser),
    Work(Res.string.side_work, Res.string.side_work_hint, ChatControl.Memory),
}

private val TabSpacing = 4.dp

private class Tab {
    var width = 0
    var view by mutableStateOf<View?>(null)
    val locations = mutableStateListOf<FilesLocation>()
}

private class SupportTabs {
    val tabs = mutableStateListOf(Tab())
    var current by mutableStateOf(tabs.first())

    fun add() {
        current = Tab().also { tabs.add(it) }
    }

    fun reorder(tab: Tab, offset: Float, spacing: Int): Float {
        var remaining = offset
        val step = if (offset > 0) 1 else -1
        var index = tabs.indexOf(tab)
        while (index + step in tabs.indices) {
            val distance = tabs[index + step].width + spacing
            if (remaining * step <= distance / 2f) break
            tabs.add(index + step, tabs.removeAt(index))
            index += step
            remaining -= step * distance
        }
        return remaining
    }

    fun remove(tab: Tab) {
        val index = tabs.indexOf(tab)
        tabs.remove(tab)
        if (tabs.isEmpty()) add()
        else if (tab == current) current = tabs[minOf(index, tabs.lastIndex)]
    }
}

@Composable
private fun Modifier.dragTab(model: SupportTabs, tab: Tab): Modifier {
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    return onSizeChanged { tab.width = it.width }
        .zIndex(if (dragging) 1f else 0f)
        .pointerInput(tab, direction) {
            val spacing = TabSpacing.roundToPx()
            detectHorizontalDragGestures(
                onDragStart = { dragging = true },
                onDragCancel = { dragging = false; offset = 0f },
                onDragEnd = { dragging = false; offset = 0f },
            ) { _, delta ->
                offset = direction * model.reorder(tab, direction * (offset + delta), spacing)
            }
        }
        .graphicsLayer { translationX = offset }
}

private val LocalTabs = staticCompositionLocalOf<SupportTabs> { error("Missing workspace") }

@Composable
internal fun WithSupportTabs(thread: String?, project: String?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalTabs provides remember(thread, project) { SupportTabs() }, content = content)
}

@Composable
internal actual fun SupportPane(state: WorkbenchState, overlay: Boolean) {
    val model = LocalTabs.current
    val active = model.current
    val selected = state.selected
    val api = state.api.pages
    val scroll = rememberScrollState()
    LaunchedEffect(active, scroll.maxValue) {
        if (active == model.tabs.last()) scroll.scrollTo(scroll.maxValue)
    }
    WorkspaceBackHandler(overlay) { state.supportOpen = false }
    Surface(Modifier.fillMaxSize()) {
        Column {
            WorkspaceHeader(leading = overlay, draggable = false) {
                Row(Modifier.weight(1f).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(TabSpacing), verticalAlignment = Alignment.CenterVertically) {
                    for (tab in model.tabs) key(tab) {
                        val view = tab.view
                        val drag = if (LocalDesktopUi.current) Modifier.dragTab(model, tab) else Modifier
                        Surface(
                            modifier = drag.rowAction(enabled = active != tab) { model.current = tab },
                            color = if (active == tab) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Row(Modifier.padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (view != null) ControlIcon(view.icon, size = 15.dp)
                                Text(stringResource(view?.title ?: Res.string.side_new), style = MaterialTheme.typography.labelLarge)
                                ActionIcon(ChatControl.Close, stringResource(Res.string.side_close_tab)) {
                                    if (model.tabs.size == 1 && view == null) state.supportOpen = false
                                    else model.remove(tab)
                                }
                            }
                        }
                    }
                }
                ActionIcon(ChatControl.Plus, stringResource(Res.string.side_new), click = model::add)
                ActionIcon(ChatControl.Support, stringResource(Res.string.support_close)) { state.supportOpen = false }
            }
            key(active) {
                when (val view = active.view) {
                    null -> PaneData(centered = true, load = {
                        val features = api.request("/api/status").getJSONObject("features")
                        val browser = features.optBoolean("browser") && (selected == null ||
                            api.request("/api/threads/" + encodePath(selected.id)).getJSONObject("thread")
                                .getJSONObject("configuration").optJSONArray("browser_bindings")?.strings()?.contains("host") != false)
                        View.entries.filter {
                            when (it) {
                                View.Files -> features.optBoolean("host_files")
                                View.Changes -> features.optBoolean("host_git")
                                View.Terminal -> features.optBoolean("host_terminal")
                                View.Browser -> browser
                                View.Work -> selected != null
                            }
                        }
                    }) { choices ->
                        Text(stringResource(Res.string.side_open), style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        if (choices.isEmpty()) Note(stringResource(Res.string.nfiles_disabled))
                        choices.forEach { item ->
                            ListItem(
                                headlineContent = { Text(stringResource(item.title)) },
                                supportingContent = { Text(stringResource(item.hint)) },
                                leadingContent = { ControlIcon(item.icon) },
                                trailingContent = { ControlIcon(ChatControl.Right) },
                                modifier = Modifier.rowAction { active.view = item },
                            )
                        }
                    }
                    View.Files, View.Changes -> NativeFiles(api, selected?.let { WorkspaceThread(it.id, it.title) },
                        changes = view == View.Changes, history = active.locations)
                    View.Work -> PaneData(view.title, state.running, load = {
                        api.request("/api/threads/" + encodePath(requireNotNull(selected).id) + "/work?include=tasks&include=notes")
                    }) { data ->
                        val tasks = data.getJSONObject("tasks").optJSONObject("page")?.optJSONArray("tasks").objects()
                        val notes = data.getJSONObject("notes").optJSONObject("page")?.optJSONArray("notes").objects()
                        if (notes.isEmpty() && tasks.isEmpty()) Note(stringResource(Res.string.side_empty_work))
                        tasks.forEach { task ->
                            ListItem(headlineContent = { Text(task.getString("subject")) },
                                supportingContent = { Text(task.getString("status")) },
                                leadingContent = { ControlIcon(if (task.optString("status") == "completed") ChatControl.Check else ChatControl.Draft) })
                        }
                        notes.forEach { note ->
                            ListItem(headlineContent = { Text(note.getString("key")) },
                                supportingContent = { SelectionContainer { Text(note.getString("value")) } })
                        }
                    }
                    View.Terminal -> PaneData(view.title, load = {
                        JSONArray(api.response("/api/host/terminals", null, "GET")).objects()
                    }) { sessions ->
                        if (sessions.isEmpty()) Note(stringResource(Res.string.side_empty_terminal))
                        sessions.forEach { session ->
                            ListItem(
                                headlineContent = { Text(session.getString("shell")) },
                                supportingContent = { Text(session.getString("cwd"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                trailingContent = { Text(session.getString("state")) },
                            )
                            A13nTextButton({ state.openWorkspace(session.getString("terminal_id")) }) {
                                Text(stringResource(Res.string.chat_open_web))
                            }
                        }
                    }
                    View.Browser -> if (selected == null) Note(stringResource(Res.string.side_choose_chat))
                    else PaneData(view.title, load = {
                        api.request("/api/threads/" + encodePath(selected.id) + "/browser")
                    }) { browser ->
                        val status = when (val value = browser.getString("status")) {
                            "disabled" -> stringResource(Res.string.side_browser_disabled)
                            "starting" -> stringResource(Res.string.side_browser_starting)
                            "enabled" -> stringResource(Res.string.side_browser_enabled)
                            "ready" -> stringResource(Res.string.side_browser_ready)
                            "stopped" -> stringResource(Res.string.side_browser_stopped)
                            "failed" -> stringResource(Res.string.side_browser_failed)
                            else -> value
                        }
                        ListItem(headlineContent = { Text(status) },
                            supportingContent = { Text(browser.optString("url")) },
                            leadingContent = { ControlIcon(ChatControl.Browser) })
                        (browser.opt("error") as? String)?.let { Note(it) }
                        A13nTextButton({ state.openWorkspace() }) { Text(stringResource(Res.string.chat_open_web)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T : Any> PaneData(
    title: StringResource? = null, running: Boolean = false, centered: Boolean = false,
    load: suspend () -> T, content: @Composable (T) -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var body by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(attempt, running) {
        issue = null
        chatRequest({ issue = it }) { body = load() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 16.dp),
        verticalArrangement = if (centered) Arrangement.Center else Arrangement.Top) {
        if (title != null || issue != null) Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title?.let { stringResource(it) }.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            A13nTextButton({ attempt++ }) { Text(stringResource(Res.string.ext_refresh)) }
        }
        if (issue != null) ChatIssueText(issue!!, Modifier.padding(12.dp))
        else body?.let { content(it) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
