package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nSize
import com.saurlax.a13ngo.ui.components.A13nTextButton
import com.saurlax.a13ngo.ui.components.A13nTheme
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.saurlax.a13ngo.ui.resources.*
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Page(val title: StringResource) {
    Root(Res.string.picker_title), Agent(Res.string.thopt_agent), Model(Res.string.thopt_model), Thinking(Res.string.thopt_thinking), Speed(Res.string.picker_speed), Reasoning(Res.string.thopt_reasoning)
}

private class MenuPosition(val margin: Int, val compact: Boolean) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val bottom = windowSize.height - popupContentSize.height - margin
        if (compact) return IntOffset((windowSize.width - popupContentSize.width) / 2, bottom)
        val right = windowSize.width - popupContentSize.width - margin
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val above = anchorBounds.top - popupContentSize.height - margin
        return IntOffset(x.coerceIn(margin, maxOf(margin, right)),
            if (above >= margin) above else minOf(anchorBounds.bottom + margin, bottom).coerceAtLeast(0))
    }
}

@Composable
private fun reasoningName(mode: String?) = when (mode) {
    null, "default" -> stringResource(Res.string.thopt_default)
    "standard" -> stringResource(Res.string.thopt_standard)
    else -> mode.replaceFirstChar { it.uppercase() }
}

@Composable
private fun speedName(value: String?) = when (value) {
    "true", "on" -> stringResource(Res.string.speed_fast)
    "ultrafast" -> stringResource(Res.string.thopt_ultra)
    else -> stringResource(Res.string.thopt_standard)
}

@Composable
internal fun ComposerSettings(state: WorkbenchState) {
    val thread = state.selected
    val agent = state.agent
    val model = state.model
    val external = agent?.external == true
    val settings = if (external) null else model?.options
    val controls = state.controls
    val effort = settings?.efforts?.find { it.value == (controls.thinking ?: settings.defaultEffort) }?.label
    val speed = speedName(controls.fast ?: settings?.speed)
    val label = if (external) thread?.modelLabel ?: agent.name else
        model?.name ?: thread?.modelLabel ?: thread?.model ?: stringResource(Res.string.thopt_model)
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val compact = with(density) { window.width.toDp() < 640.dp }
    var open by remember(thread?.id) { mutableStateOf(false) }
    val editable = !state.writing && !state.readFailed && !state.loadingChat && !state.readingFile
    val description = stringResource(Res.string.picker_title)
    val desktop = LocalDesktopUi.current
    val trigger = if (desktop) Modifier.height(A13nSize.Compact.height).padding(A13nTheme.triggerPadding)
        else Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
    Box {
        Row(Modifier.rowAction(enabled = thread == null || thread.canChangeModel || external, radius = if (desktop) A13nSize.Compact.radius else 8.dp) {
                if (state.catalog.needsSetup) state.panel = Panel.Setup else open = true
            }.semantics { contentDescription = description }
            .then(trigger),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            ChatModelIcon(if (external) null else model?.description, label, 16.dp)
            Text(if (compact) label.substringAfter(" · ") else label, Modifier.weight(1f, fill = false),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (effort != null) Detail(effort)
            if (!external && (controls.fast ?: settings?.speed) in setOf("true", "on", "ultrafast")) ControlIcon(ChatControl.Fast)
            ControlIcon(ChatControl.Down, MaterialTheme.colorScheme.onSurfaceVariant, size = A13nTheme.chevronSize)
        }
        if (!open) return@Box
        val position = remember(density, compact) { MenuPosition(with(density) { 8.dp.roundToPx() }, compact) }
        Popup(position, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
            var page by remember { mutableStateOf(Page.Root) }
            val width = with(density) { window.width.toDp() - 24.dp }
            val height = with(density) { window.height.toDp() * .65f }
            Surface(Modifier.width(if (compact) width else 312.dp).heightIn(max = minOf(height, 540.dp)),
                shape = if (desktop) A13nTheme.menuShape else RoundedCornerShape(14.dp), shadowElevation = 8.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(5.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (page != Page.Root) ActionIcon(ChatControl.Back, stringResource(Res.string.mobile_back)) { page = Page.Root }
                        Text(stringResource(page.title), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
                        ActionIcon(ChatControl.Close, stringResource(Res.string.sch_close)) { open = false }
                    }
                    if (state.writing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    key(page) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            if (state.running) Note(stringResource(Res.string.next_run))
                            state.issue?.let { Text(it, Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error) }
                            CompositionLocalProvider(LocalMenuEnabled provides editable) {
                                when (page) {
                                    Page.Root -> {
                                        Setting(stringResource(Res.string.thopt_agent), agent?.name ?: thread?.agent ?: stringResource(Res.string.cr_agent)) { page = Page.Agent }
                                        if (!external) {
                                            Setting(stringResource(Res.string.thopt_model), label, model) { page = Page.Model }
                                            val thinking = when {
                                                controls.thinking != null -> effort ?: stringResource(Res.string.selection_unavailable)
                                                effort != null -> "$effort · ${stringResource(Res.string.thopt_default)}"
                                                else -> settings?.summary ?: stringResource(Res.string.thopt_default)
                                            }
                                            Setting(stringResource(Res.string.thopt_thinking), thinking) { page = Page.Thinking }
                                            if (settings?.supportsReasoning == true || controls.reasoning != null ||
                                                settings?.reasoning?.let { it != "default" } == true) {
                                                Setting(stringResource(Res.string.thopt_reasoning), reasoningName(controls.reasoning ?: settings?.reasoning)) { page = Page.Reasoning }
                                            }
                                            Setting(stringResource(Res.string.picker_speed), speed) { page = Page.Speed }
                                        }
                                    }
                                    Page.Agent, Page.Model -> ResourceChoices(state, page == Page.Agent, { page = Page.Root }) {
                                        open = false
                                        state.panel = Panel.Setup
                                    }
                                    Page.Thinking -> ThinkingChoices(settings, controls.thinking) {
                                        state.changeControls(controls.copy(thinking = it))
                                    }
                                    Page.Speed -> SpeedChoices(settings, controls.fast, model?.description?.startsWith("openai-codex:") == true) {
                                        state.changeControls(controls.copy(fast = it))
                                        page = Page.Root
                                    }
                                    Page.Reasoning -> {
                                        val selected = controls.reasoning
                                        Choice(stringResource(Res.string.model_setting), selected == null) {
                                            state.changeControls(controls.copy(reasoning = null))
                                            page = Page.Root
                                        }
                                        listOf("standard", "pro").forEach { mode ->
                                            Choice(reasoningName(mode), selected == mode,
                                                enabled = settings?.supportsReasoning == true) {
                                                state.changeControls(controls.copy(reasoning = mode))
                                                page = Page.Root
                                            }
                                        }
                                        settings?.reasoningReason?.let { Note(it) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val LocalMenuEnabled = compositionLocalOf { true }

@Composable
private fun Detail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Setting(title: String, value: String, model: ChatChoice? = null, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowAction(enabled = LocalMenuEnabled.current, onClick = choose)
        .padding(horizontal = 8.dp, vertical = if (LocalDesktopUi.current) 6.dp else 9.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically) {
            if (model != null) ChatModelIcon(model.description, model.name, 16.dp)
            Detail(value, Modifier.weight(1f, fill = false))
        }
        ControlIcon(ChatControl.Right, MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Choice(title: String, selected: Boolean, detail: String? = null, model: ChatChoice? = null,
                   enabled: Boolean = true, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowAction(enabled = LocalMenuEnabled.current && enabled, onClick = choose)
        .padding(horizontal = 8.dp, vertical = if (LocalDesktopUi.current) 6.dp else 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (model != null) ChatModelIcon(model.description, model.name, 16.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium,
                color = LocalContentColor.current.copy(alpha = if (enabled) 1f else .4f))
            if (detail != null) Detail(detail)
        }
        if (selected) ControlIcon(ChatControl.Check)
    }
}

@Composable
private fun ResourceChoices(state: WorkbenchState, agents: Boolean, back: () -> Unit, add: () -> Unit) {
    val thread = state.selected
    val catalog = state.catalog
    val choices = if (agents) catalog.agents else catalog.models
    val selected = if (thread != null) {
        if (agents) thread.agent else thread.model
    } else if (agents) state.defaults.agent else state.defaults.model
    val inherited = if (agents) {
        if (thread == null) state.project?.defaultAgent ?: catalog.defaultAgent else null
    } else state.agent?.defaultModel
    fun choose(id: String?) {
        if (agents) state.chooseAgent(id) else state.chooseModel(id)
        back()
    }
    var query by remember { mutableStateOf("") }
    if (choices.size > 6) FilterField(query, { query = it }, if (agents) stringResource(Res.string.search_agents) else stringResource(Res.string.search_models))
    val visible = choices.filter { it.name.contains(query, true) || it.id.contains(query, true) || it.description?.contains(query, true) == true }
    if (query.isEmpty() && (!agents || inherited != null)) {
        val default = choices.find { it.id == inherited }
        Choice(default?.name ?: stringResource(Res.string.cr_model), selected == null,
            if (agents) stringResource(Res.string.follow_project) else stringResource(Res.string.follow_agent), if (agents) null else default) { choose(null) }
    }
    visible.forEach { item ->
        val model = if (agents) catalog.models.find { it.id == item.defaultModel } else item
        Choice(item.name, item.id == selected, if (agents) item.id else item.description, model) { choose(item.id) }
    }
    if (visible.isEmpty()) Note(stringResource(Res.string.no_options))
    if (!agents) A13nTextButton(add, enabled = LocalMenuEnabled.current) {
        ControlIcon(ChatControl.Plus)
        Text(stringResource(Res.string.add_model))
    }
}

@Composable
private fun ThinkingChoices(options: ModelOptions?, value: String?, choose: (String?) -> Unit) {
    val efforts = options?.efforts.orEmpty()
    val current = efforts.indexOfFirst { it.value == (value ?: options?.defaultEffort) }
    var drag by remember { mutableStateOf<Float?>(null) }
    if (efforts.size > 1) {
        val preview = efforts[(drag?.roundToInt() ?: current).coerceAtLeast(0)]
        Text(if (drag == null && current < 0) options?.summary ?: stringResource(Res.string.thopt_default) else preview.label,
            Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleSmall)
        Slider(drag ?: current.coerceAtLeast(0).toFloat(), { drag = it }, Modifier.padding(horizontal = 10.dp),
            enabled = LocalMenuEnabled.current, steps = efforts.size - 2, valueRange = 0f..efforts.lastIndex.toFloat(),
            onValueChangeFinished = {
                drag?.let {
                    val selected = efforts[it.roundToInt()]
                    if (selected.disabled == null) choose(selected.value)
                }
                drag = null
            })
        if (drag != null) Note(preview.disabled ?: preview.description.orEmpty())
    }
    Choice(stringResource(Res.string.model_setting), value == null, options?.summary) { choose(null) }
    efforts.forEach {
        Choice(it.label, value == it.value, it.disabled, enabled = it.disabled == null) { choose(it.value) }
    }
    options?.thinkingReason?.let { Note(it) }
}

@Composable
private fun SpeedChoices(options: ModelOptions?, value: String?, codex: Boolean, choose: (String?) -> Unit) {
    Choice(stringResource(Res.string.model_setting) + " · " + speedName(options?.speed), value == null) { choose(null) }
    Choice(stringResource(Res.string.thopt_standard), value == "false", enabled = options?.fast == true) { choose("false") }
    Choice(stringResource(Res.string.speed_fast), value == "true", enabled = options?.fast == true) { choose("true") }
    if (options?.ultra == true || codex || value == "ultrafast") {
        Choice(stringResource(Res.string.thopt_ultra), value == "ultrafast", options?.ultraReason, enabled = options?.ultra == true) { choose("ultrafast") }
    }
    Note(options?.fastReason ?: stringResource(Res.string.fast_cost))
}
