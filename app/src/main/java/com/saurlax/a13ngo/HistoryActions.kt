package com.saurlax.a13ngo

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

internal enum class HistoryAction(@param:StringRes val label: Int, val path: String) {
    Worker(R.string.chat_worker, "M4 17C-2 6 12 -2 19 6C26 15 15 25 7 20L2 22Z"),
    Up(R.string.chat_up, "M12 21V3M4 11L12 3L20 11"),
    Down(R.string.chat_down, "M12 3V21M4 13L12 21L20 13"),
    Unread(R.string.chat_mark_unread, "M2 5H22V19H2ZM2 5L12 13L22 5"),
    Pin(R.string.chat_pin, "M7 3H17L16 5V10L19 14V15H5V14L8 10V5ZM12 15V22"),
    Star(R.string.chat_star, "M12 2L15 8.5L22 9.5L17 14.5L18 21.5L12 18L6 21.5L7 14.5L2 9.5L9 8.5Z"),
    Rename(R.string.chat_rename, "M3 16L16 3Q17 2 18 3L21 6Q22 7 21 8L8 21H3ZM13 6L18 11"),
    Share(R.string.chat_share, "M8 11L16 6M8 13L16 18M8 12a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M22 5a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M22 19a3 3 0 1 0 -6 0a3 3 0 1 0 6 0"),
    Details(R.string.chat_details_web, "M3 7H7M12 7H21M3 17H13M18 17H21M12 7a2.5 2.5 0 1 0 -5 0a2.5 2.5 0 1 0 5 0M18 17a2.5 2.5 0 1 0 -5 0a2.5 2.5 0 1 0 5 0"),
    Fork(R.string.chat_fork, "M5 8V10Q5 13 8 13H16Q19 13 19 10V8M12 13V16M8 5a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M22 5a3 3 0 1 0 -6 0a3 3 0 1 0 6 0M15 19a3 3 0 1 0 -6 0a3 3 0 1 0 6 0"),
    Promote(R.string.chat_promote, "M9 2H15V8H9ZM12 8V12M5 16V12H19V16M2 16H8V22H2ZM16 16H22V22H16Z"),
    Followup(R.string.chat_enable_followup, Promote.path),
    Archive(R.string.chat_archive, "M2 4H22V8H2ZM4 8V21H20V8M9 12H15"),
    Delete(R.string.chat_delete, "M3 6H21M9 6V3H15V6M5 6L6 21H18L19 6M10 10V17M14 10V17");

    @StringRes
    fun labelFor(row: HistoryThread): Int = when {
        this == Pin && row.pinned -> R.string.chat_unpin
        this == Star && row.starred -> R.string.chat_unstar
        this == Followup && row.autoFollowup -> R.string.chat_pause_followup
        this == Archive && row.archived -> R.string.chat_restore
        else -> label
    }
}

@Composable
internal fun HistoryGlyph(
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
internal fun HistoryActions(
    row: HistoryThread,
    enabled: Boolean,
    sortable: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onAction: (HistoryAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(R.string.chat_actions, row.thread.title ?: stringResource(R.string.chat_new))
    Box {
        IconButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label },
        ) {
            val color = LocalContentColor.current
            Canvas(Modifier.size(20.dp)) {
                for (i in -1..1) drawCircle(color, 1.65.dp.toPx(), center + Offset(0f, i * 6.dp.toPx()))
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = 186.dp),
            shape = RoundedCornerShape(14.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            offset = DpOffset(0.dp, 2.dp),
        ) {
            @Composable
            fun item(action: HistoryAction, enabled: Boolean = true) {
                val destructive = action == HistoryAction.Delete
                val filled = (action == HistoryAction.Pin && row.pinned) || (action == HistoryAction.Star && row.starred)
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(action.labelFor(row)),
                            color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                    },
                    leadingIcon = {
                        HistoryGlyph(action, Modifier.size(19.dp), filled,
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
