package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nDropdownMenu
import com.saurlax.a13ngo.ui.components.A13nDropdownMenuItem
import com.saurlax.a13ngo.ui.components.A13nSize
import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import com.saurlax.a13ngo.ui.ChatControl
import com.saurlax.a13ngo.ui.ControlIcon
import com.saurlax.a13ngo.ui.HistoryMenuButton
import com.saurlax.a13ngo.ui.LocalDesktopUi
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.HistoryStatus
import com.saurlax.a13ngo.ui.HistoryThread
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class HistoryGrouping(val label: StringResource, val option: StringResource) {
    Projects(Res.string.chat_group_projects, Res.string.chat_history_project),
    Status(Res.string.chat_group_status, Res.string.chat_group_status_option),
    Recent(Res.string.chat_group_recent, Res.string.chat_group_none_option),
}

internal data class HistorySection(
    val id: String,
    val threads: List<HistoryThread>,
    val title: String? = null,
    val label: StringResource? = null,
)

internal fun groupHistory(rows: List<HistoryThread>, grouping: HistoryGrouping): List<HistorySection> {
    val (pinned, threads) = rows.associateBy { it.thread.id }.values.partition { it.pinned }
    return buildList {
        if (pinned.isNotEmpty()) add(HistorySection("pinned", pinned, label = Res.string.chat_history_pinned))
        when (grouping) {
            HistoryGrouping.Projects -> {
                val projects = threads.groupBy { it.projectId }
                for ((id, rowsByProject) in projects) {
                    if (id != null) add(HistorySection("project:$id", rowsByProject, title = rowsByProject.first().projectName))
                }
                projects[null]?.let {
                    add(HistorySection("projectless", it, label = Res.string.chat_history_no_project))
                }
            }
            HistoryGrouping.Status -> {
                val (active, inactive) = threads.partition {
                    it.status == HistoryStatus.Running || it.status == HistoryStatus.Preparing
                }
                val (attention, completed) = inactive.partition { it.status != null || it.unread }
                if (attention.isNotEmpty()) add(
                    HistorySection("attention", attention, label = Res.string.chat_history_attention),
                )
                if (active.isNotEmpty()) add(HistorySection("active", active, label = Res.string.chat_history_active))
                if (completed.isNotEmpty()) add(HistorySection("completed", completed, label = Res.string.chat_history_completed))
            }
            HistoryGrouping.Recent -> if (threads.isNotEmpty()) {
                add(HistorySection("recent", threads.sortedByDescending { it.touchedAt }))
            }
        }
    }
}

@Composable
internal fun HistoryDisplayMenu(
    grouping: HistoryGrouping,
    groupBy: (HistoryGrouping) -> Unit,
    metadata: Set<HistoryField>,
    toggleField: (HistoryField) -> Unit,
) {
    var showing by remember { mutableStateOf(false) }
    val displayLabel = stringResource(Res.string.chat_history_display)
    val desktop = LocalDesktopUi.current
    val inset = if (desktop) Modifier.heightIn(min = A13nSize.Default.height).padding(end = 4.dp) else Modifier.padding(end = 12.dp)
    Box(Modifier.fillMaxWidth().then(inset), contentAlignment = Alignment.CenterEnd) {
        Box {
            if (desktop) HistoryMenuButton(displayLabel) { showing = true }
            else A13nTextButton(
                onClick = { showing = true },
                modifier = Modifier.size(36.dp).semantics { contentDescription = displayLabel },
                mobilePadding = PaddingValues(0.dp),
            ) {
                Text("•••", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            A13nDropdownMenu(expanded = showing, onDismissRequest = { showing = false }) {
                HistoryMenuLabel(Res.string.chat_history_group_by)
                HistoryGrouping.entries.forEach { mode ->
                    A13nDropdownMenuItem(
                        text = { Text(stringResource(mode.option)) },
                        leadingIcon = {
                            if (!desktop) RadioButton(selected = mode == grouping, onClick = null)
                            else Box(Modifier.size(16.dp)) { if (mode == grouping) ControlIcon(ChatControl.Check) }
                        },
                        modifier = Modifier.semantics { selected = mode == grouping },
                        onClick = {
                            groupBy(mode)
                            showing = false
                        },
                    )
                }
                HorizontalDivider()
                HistoryMenuLabel(Res.string.chat_history_show)
                HistoryField.entries.forEach { field ->
                    val enabled = field in metadata
                    A13nDropdownMenuItem(
                        text = { Text(stringResource(field.label)) },
                        leadingIcon = { HistoryFieldIcon(field) },
                        trailingIcon = {
                            if (!desktop) Checkbox(checked = enabled, onCheckedChange = null)
                            else if (enabled) ControlIcon(ChatControl.Check)
                        },
                        modifier = Modifier.semantics { toggleableState = ToggleableState(enabled) },
                        onClick = { toggleField(field) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryMenuLabel(label: StringResource) {
    Text(
        stringResource(label),
        Modifier.padding(start = 12.dp, top = 4.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun HistoryHeading(section: HistorySection, expanded: Boolean, toggle: () -> Unit) {
    val action = stringResource(if (expanded) Res.string.chat_history_collapse else Res.string.chat_history_expand)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics { heading() }
            .rowAction(onClickLabel = action, role = Role.Button, onClick = toggle)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HistoryCaret(expanded)
        Text(
            section.title ?: stringResource(requireNotNull(section.label)),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (section.label == Res.string.chat_history_attention || section.label == Res.string.chat_history_active) {
            Text(section.threads.size.toString(), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HistoryCaret(expanded: Boolean) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(16.dp)) {
        val unit = size.width / 16
        val start = if (expanded) Offset(5 * unit, 7 * unit) else Offset(7 * unit, 5 * unit)
        val tip = if (expanded) Offset(8 * unit, 10 * unit) else Offset(10 * unit, 8 * unit)
        val end = if (expanded) Offset(11 * unit, 7 * unit) else Offset(7 * unit, 11 * unit)
        drawLine(color, start, tip, 1.5f * unit, StrokeCap.Round)
        drawLine(color, tip, end, 1.5f * unit, StrokeCap.Round)
    }
}
