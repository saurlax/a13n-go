package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

enum class HistoryStatus { Preparing, Running, Waiting, Failed, Unknown }

fun historyStatus(pending: Boolean, activity: String?, waitingWorker: Boolean, workers: Int, outcome: String?) = when {
    pending -> HistoryStatus.Waiting
    activity == "preparing" -> HistoryStatus.Preparing
    activity == "running" -> HistoryStatus.Running
    waitingWorker -> HistoryStatus.Waiting
    workers > 0 -> HistoryStatus.Running
    outcome == "failed" -> HistoryStatus.Failed
    outcome == "unknown" -> HistoryStatus.Unknown
    else -> null
}

enum class HistoryAction(val label: StringResource, val path: String) {
    Worker(Res.string.chat_worker, "M4 17C-2 6 12 -2 19 6C26 15 15 25 7 20L2 22Z"),
    Up(Res.string.chat_up, "M12 21V3M4 11L12 3L20 11"),
    Down(Res.string.chat_down, "M12 3V21M4 13L12 21L20 13"),
    Unread(Res.string.chat_mark_unread, "M2 5H22V19H2ZM2 5L12 13L22 5"),
    Pin(Res.string.chat_pin, "M7 3H17L16 5V10L19 14V15H5V14L8 10V5ZM12 15V22"),
    Star(Res.string.chat_star, "M12 2L15 8.5L22 9.5L17 14.5L18 21.5L12 18L6 21.5L7 14.5L2 9.5L9 8.5Z"),
    Rename(Res.string.chat_rename, "M3 16L16 3Q17 2 18 3L21 6Q22 7 21 8L8 21H3ZM13 6L18 11"),
    Share(Res.string.chat_share, "M8 11L16 6M8 13L16 18M8 12a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M22 5a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M22 19a3 3 0 1 0 -6 0a3 3 0 1 0 6 0"),
    Details(Res.string.chat_details_web, "M3 7H7M12 7H21M3 17H13M18 17H21M12 7a2.5 2.5 0 1 0 -5 0a2.5 2.5 0 1 0 5 0M18 17a2.5 2.5 0 1 0 -5 0a2.5 2.5 0 1 0 5 0"),
    Fork(Res.string.chat_fork, "M5 8V10Q5 13 8 13H16Q19 13 19 10V8M12 13V16M8 5a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M22 5a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M15 19a3 3 0 1 0 -6 0a3 3 0 1 0 6 0"),
    Promote(Res.string.chat_promote, "M9 2H15V8H9ZM12 8V12M5 16V12H19V16M2 16H8V22H2ZM16 16H22V22H16Z"),
    Followup(Res.string.chat_enable_followup, Promote.path),
    Archive(Res.string.chat_archive, "M2 4H22V8H2ZM4 8V21H20V8M9 12H15"),
    Delete(Res.string.chat_delete, "M3 6H21M9 6V3H15V6M5 6L6 21H18L19 6M10 10V17M14 10V17");

    internal fun labelFor(row: HistoryThread): StringResource = when {
        this == HistoryAction.Pin && row.pinned -> Res.string.chat_unpin
        this == HistoryAction.Star && row.starred -> Res.string.chat_unstar
        this == HistoryAction.Followup && row.autoFollowup -> Res.string.chat_pause_followup
        this == HistoryAction.Archive && row.archived -> Res.string.chat_restore
        else -> label
    }
}

@Composable
private fun HistoryGlyph(
    action: HistoryAction,
    modifier: Modifier,
    filled: Boolean = false,
    color: Color = LocalContentColor.current,
) {
    val path = remember(action) { PathParser().parsePathString(action.path).toPath() }
    Canvas(modifier) {
        scale(size.width / 24, pivot = Offset.Zero) {
            if (filled) drawPath(path, color)
            drawPath(path, color, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun HistoryMenuButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.size(24.dp).semantics { contentDescription = label; if (!enabled) disabled() }
            .rowAction(enabled = enabled, radius = 6.dp, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            for (i in -1..1) drawCircle(color, 1.25.dp.toPx(), center + Offset(i * 5.dp.toPx(), 0f),
                alpha = if (enabled) 1f else .38f)
        }
    }
}

@Composable
internal fun HistoryActions(
    row: HistoryThread,
    enabled: Boolean,
    sortable: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onAction: (HistoryAction) -> Unit,
) {
    val label = stringResource(Res.string.chat_actions, row.thread.title ?: stringResource(Res.string.chat_new))
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (LocalDesktopUi.current) HistoryMenuButton(label, enabled) { expanded = true }
        else IconButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.size(36.dp).semantics { contentDescription = label },
        ) {
            val color = LocalContentColor.current
            Canvas(Modifier.size(20.dp)) {
                for (i in -1..1) drawCircle(color, 1.65.dp.toPx(), center + Offset(0f, i * 6.dp.toPx()))
            }
        }
        WorkspaceDropdown(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 186.dp),
            offset = DpOffset(0.dp, 2.dp),
        ) {
            @Composable
            fun item(action: HistoryAction, enabled: Boolean = true) {
                val destructive = action == HistoryAction.Delete
                val filled = (action == HistoryAction.Pin && row.pinned) || (action == HistoryAction.Star && row.starred)
                WorkspaceMenuItem(
                    text = {
                        Text(
                            stringResource(action.labelFor(row)),
                            color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                    },
                    leadingIcon = {
                        HistoryGlyph(action, Modifier.size(if (LocalDesktopUi.current) 16.dp else 19.dp), filled,
                            if (destructive) MaterialTheme.colorScheme.error else LocalContentColor.current)
                    },
                    enabled = enabled,
                    onClick = {
                        expanded = false
                        onAction(action)
                    },
                )
            }

            val coordinator = row.role == "coordinator"
            val independent = !row.child && row.role != "worker"
            val editable = !row.child && !row.memory && row.source != "computer"
            val regular = editable && row.thread.id != "thread_bot" && row.source != "live"
            if (coordinator) item(HistoryAction.Worker, !row.archived)
            if (independent && !row.archived && sortable) {
                item(HistoryAction.Up, canMoveUp)
                item(HistoryAction.Down, canMoveDown)
            }
            if (independent && !row.archived && !row.memory) item(HistoryAction.Unread)
            if (regular && independent && !row.scheduled) {
                item(HistoryAction.Pin)
            }
            if (editable && independent) {
                item(HistoryAction.Star)
            }
            if (editable && row.thread.id != "thread_bot") item(HistoryAction.Rename)
            if (regular && !row.appOwned) item(HistoryAction.Share)
            item(HistoryAction.Details)
            if (row.role == "ordinary" && !row.child && !row.memory && (row.source == "agent" || row.source == "acp_agent")) {
                item(HistoryAction.Fork)
            }
            if (row.role == "ordinary" && row.projectId != null) {
                item(HistoryAction.Promote, !row.appOwned && !row.archived && row.inactive && !row.pending)
            }
            if (coordinator) {
                item(HistoryAction.Followup)
            }
            if (regular && !row.scheduled) {
                item(HistoryAction.Archive, row.inactive && (row.archived || row.activeWorkers == 0))
                item(HistoryAction.Delete)
            }
        }
    }
}

@Composable
internal fun HistoryRow(
    row: HistoryThread,
    active: Boolean,
    enabled: Boolean,
    sortable: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    canOpen: Boolean = true,
    metadata: @Composable () -> Unit,
    onAction: (HistoryAction) -> Unit,
    open: () -> Unit,
) {
    val workersDescription = stringResource(Res.string.chat_history_workers, row.activeWorkers)
    val unreadDescription = stringResource(Res.string.chat_history_unread)
    val starredDescription = stringResource(Res.string.chat_history_starred)
    val statusDescription = row.status?.let {
        stringResource(when (it) {
            HistoryStatus.Preparing -> Res.string.chat_history_preparing
            HistoryStatus.Running -> Res.string.chat_history_running
            HistoryStatus.Waiting -> Res.string.chat_history_waiting
            HistoryStatus.Failed -> Res.string.chat_history_failed
            HistoryStatus.Unknown -> Res.string.chat_history_unknown
        })
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { selected = active },
        shape = RoundedCornerShape(12.dp),
        color = if (active) colors.primaryContainer else Color.Transparent,
        contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(Modifier.rowAction(enabled = enabled && canOpen, onClick = open)
            .padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        row.pinned -> HistoryGlyph(HistoryAction.Pin, Modifier.size(16.dp))
                        row.role == "coordinator" -> HistoryGlyph(HistoryAction.Promote, Modifier.size(16.dp))
                        else -> Unit
                    }
                    Text(
                        row.thread.title ?: stringResource(Res.string.chat_new),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (active || row.unread) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (row.activeWorkers > 0) {
                        Text(row.activeWorkers.toString(), Modifier.semantics { contentDescription = workersDescription },
                            style = MaterialTheme.typography.labelSmall, color = colors.primary)
                    }
                    row.status?.let { HistoryMarker(it, statusDescription ?: it.name) }
                    if (row.unread) {
                        Canvas(Modifier.size(6.dp).semantics { contentDescription = unreadDescription }) {
                            drawCircle(colors.primary)
                        }
                    }
                    if (row.starred) {
                        HistoryGlyph(HistoryAction.Star, Modifier.size(14.dp).semantics {
                            contentDescription = starredDescription
                        }, filled = true, color = colors.onSurfaceVariant)
                    }
                }
                metadata()
            }
            HistoryActions(row, enabled, sortable, canMoveUp, canMoveDown, onAction)
        }
    }
}

@Composable
private fun HistoryMarker(status: HistoryStatus, description: String) {
    val colors = MaterialTheme.colorScheme
    val color = when (status) {
        HistoryStatus.Preparing, HistoryStatus.Running -> colors.primary
        HistoryStatus.Waiting -> colors.tertiary
        HistoryStatus.Failed, HistoryStatus.Unknown -> colors.error
    }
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
