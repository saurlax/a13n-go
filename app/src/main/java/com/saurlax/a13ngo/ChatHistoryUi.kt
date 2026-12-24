package com.saurlax.a13ngo

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class HistoryGrouping(@param:StringRes val label: Int, @param:StringRes val option: Int) {
    Projects(R.string.chat_group_projects, R.string.chat_history_project),
    Status(R.string.chat_group_status, R.string.chat_group_status_option),
    Recent(R.string.chat_group_recent, R.string.chat_group_none_option),
}

internal data class HistorySection(
    val id: String,
    val threads: List<HistoryThread>,
    val title: String? = null,
    @param:StringRes val label: Int? = null,
)

internal fun groupHistory(rows: List<HistoryThread>, grouping: HistoryGrouping): List<HistorySection> {
    val (pinned, threads) = rows.associateBy { it.thread.id }.values.partition { it.pinned }
    return buildList {
        if (pinned.isNotEmpty()) add(HistorySection("pinned", pinned, label = R.string.chat_history_pinned))
        when (grouping) {
            HistoryGrouping.Projects -> {
                val projects = threads.groupBy { it.projectId }
                for ((id, rowsByProject) in projects) {
                    if (id != null) add(HistorySection("project:$id", rowsByProject, title = rowsByProject.first().projectName))
                }
                projects[null]?.let {
                    add(HistorySection("projectless", it, label = R.string.chat_history_no_project))
                }
            }
            HistoryGrouping.Status -> {
                val (active, inactive) = threads.partition {
                    it.status == HistoryStatus.Running || it.status == HistoryStatus.Preparing
                }
                val (attention, completed) = inactive.partition { it.status != null || it.unread }
                if (attention.isNotEmpty()) add(
                    HistorySection("attention", attention, label = R.string.chat_history_attention),
                )
                if (active.isNotEmpty()) add(HistorySection("active", active, label = R.string.chat_history_active))
                if (completed.isNotEmpty()) add(HistorySection("completed", completed, label = R.string.chat_history_completed))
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
    val displayLabel = stringResource(R.string.chat_history_display)
    Box(Modifier.fillMaxWidth().padding(end = 12.dp), contentAlignment = Alignment.CenterEnd) {
        Box {
            TextButton(
                onClick = { showing = true },
                modifier = Modifier.semantics { contentDescription = displayLabel },
            ) {
                Text(stringResource(grouping.label), style = MaterialTheme.typography.labelMedium)
                HistoryCaret(expanded = true)
            }
            DropdownMenu(expanded = showing, onDismissRequest = { showing = false }) {
                HistoryMenuLabel(R.string.chat_history_group_by)
                HistoryGrouping.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(stringResource(mode.option)) },
                        leadingIcon = { RadioButton(selected = mode == grouping, onClick = null) },
                        modifier = Modifier.semantics { selected = mode == grouping },
                        onClick = {
                            groupBy(mode)
                            showing = false
                        },
                    )
                }
                HorizontalDivider()
                HistoryMenuLabel(R.string.chat_history_show)
                HistoryField.entries.forEach { field ->
                    val enabled = field in metadata
                    DropdownMenuItem(
                        text = { Text(stringResource(field.label)) },
                        leadingIcon = { HistoryFieldIcon(field) },
                        trailingIcon = { Checkbox(checked = enabled, onCheckedChange = null) },
                        modifier = Modifier.semantics { toggleableState = ToggleableState(enabled) },
                        onClick = { toggleField(field) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryMenuLabel(@StringRes label: Int) {
    Text(
        stringResource(label),
        Modifier.padding(start = 12.dp, top = 4.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun HistoryHeading(section: HistorySection, expanded: Boolean, toggle: () -> Unit) {
    val action = stringResource(if (expanded) R.string.chat_history_collapse else R.string.chat_history_expand)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics { heading() }
            .clickable(onClickLabel = action, role = Role.Button, onClick = toggle)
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
        if (section.label == R.string.chat_history_attention || section.label == R.string.chat_history_active) {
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

@Composable
internal fun HistoryRow(
    row: HistoryThread,
    active: Boolean,
    metadata: Set<HistoryField>,
    enabled: Boolean,
    sortable: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onAction: (HistoryAction) -> Unit,
    open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = open,
        modifier = Modifier.fillMaxWidth().semantics { selected = active },
        shape = RoundedCornerShape(12.dp),
        color = if (active) colors.primaryContainer else Color.Transparent,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        row.pinned -> HistoryGlyph(HistoryAction.Pin, Modifier.size(16.dp))
                        row.role == "coordinator" -> HistoryGlyph(HistoryAction.Promote, Modifier.size(16.dp))
                        else -> Spacer(Modifier.size(16.dp))
                    }
                    Text(
                        row.thread.title ?: stringResource(R.string.chat_new),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (active || row.unread) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (row.activeWorkers > 0) {
                        val workers = stringResource(R.string.chat_history_workers, row.activeWorkers)
                        Text(row.activeWorkers.toString(), Modifier.semantics { contentDescription = workers },
                            style = MaterialTheme.typography.labelSmall, color = colors.primary)
                    }
                    row.status?.let { HistoryMarker(it) }
                    if (row.unread) {
                        val unread = stringResource(R.string.chat_history_unread)
                        Canvas(Modifier.size(6.dp).semantics { contentDescription = unread }) {
                            drawCircle(colors.primary)
                        }
                    }
                    if (row.starred) {
                        val starred = stringResource(R.string.chat_history_starred)
                        Text("★", Modifier.semantics { contentDescription = starred },
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
                HistoryRowMetadata(row, metadata)
            }
            HistoryActions(row, enabled, sortable, canMoveUp, canMoveDown, onAction)
        }
    }
}

@Composable
private fun HistoryMarker(status: HistoryStatus) {
    val colors = MaterialTheme.colorScheme
    val (label, color) = when (status) {
        HistoryStatus.Preparing -> R.string.chat_history_preparing to colors.primary
        HistoryStatus.Running -> R.string.chat_history_running to colors.primary
        HistoryStatus.Waiting -> R.string.chat_history_waiting to colors.tertiary
        HistoryStatus.Failed -> R.string.chat_history_failed to colors.error
        HistoryStatus.Unknown -> R.string.chat_history_unknown to colors.error
    }
    val description = stringResource(label)
    Canvas(Modifier.size(16.dp).semantics { contentDescription = description }) {
        val unit = size.width / 16
        val outline = Stroke(width = 1.4f * unit, cap = StrokeCap.Round)
        val running = status == HistoryStatus.Running || status == HistoryStatus.Preparing
        if (running) {
            drawArc(color, -90f, 280f, false, Offset(2 * unit, 2 * unit),
                Size(12 * unit, 12 * unit), style = outline)
        } else {
            drawCircle(color, radius = 6 * unit, style = outline)
            if (status == HistoryStatus.Waiting) {
                drawLine(color, Offset(8 * unit, 4.5f * unit), center, outline.width, StrokeCap.Round)
                drawLine(color, center, Offset(10.5f * unit, 8 * unit), outline.width, StrokeCap.Round)
            } else {
                drawLine(color, Offset(8 * unit, 4.8f * unit), Offset(8 * unit, 8.4f * unit),
                    outline.width, StrokeCap.Round)
                drawCircle(color, radius = 0.7f * unit, center = Offset(8 * unit, 11 * unit))
            }
        }
    }
}
