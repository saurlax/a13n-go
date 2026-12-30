package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nDropdownMenu
import com.saurlax.a13ngo.ui.components.A13nDropdownMenuItem
import com.saurlax.a13ngo.ui.HistoryThread
import com.saurlax.a13ngo.ui.HistoryLink
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import java.time.Instant
import java.time.format.DateTimeParseException
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class HistoryField(val label: StringResource) {
    Branch(Res.string.chat_history_branch),
    Link(Res.string.chat_history_link),
    Project(Res.string.chat_history_project),
    Host(Res.string.chat_history_host),
    Updated(Res.string.chat_history_updated),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryRowMetadata(row: HistoryThread, fields: Set<HistoryField>) {
    if (fields.isEmpty()) return
    FlowRow(
        modifier = Modifier.padding(start = if (row.pinned || row.role == "coordinator") 24.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (field in HistoryField.entries) {
            if (field !in fields) continue
            val value = when (field) {
                HistoryField.Branch -> row.gitBranch ?: if (row.gitDetached) {
                    stringResource(Res.string.chat_history_detached)
                } else null
                HistoryField.Link -> {
                    if (row.links.isNotEmpty()) HistoryLinkChip(row.links)
                    null
                }
                HistoryField.Project -> if (row.projectId == null) {
                    stringResource(Res.string.chat_history_no_project)
                } else row.projectName
                HistoryField.Host -> {
                    val host = if (row.remoteHost) {
                        row.hostName ?: stringResource(Res.string.chat_history_host_unavailable)
                    } else stringResource(Res.string.chat_history_local_host)
                    if (row.additionalHosts > 0) {
                        stringResource(Res.string.chat_history_plus, host, row.additionalHosts)
                    } else host
                }
                HistoryField.Updated -> historyRelativeTime(row.touchedAt)
            }
            if (value != null) HistoryMetadataChip(field, value)
        }
    }
}

@Composable
private fun historyRelativeTime(timestamp: String): String? {
    val minutes = remember(timestamp) {
        try {
            ((Instant.now().epochSecond - Instant.parse(timestamp).epochSecond) / 60).coerceAtLeast(0)
        } catch (_: DateTimeParseException) {
            null
        }
    } ?: return null
    return when {
        minutes < 60 -> stringResource(Res.string.chat_history_minutes, minutes)
        minutes < 1440 -> stringResource(Res.string.chat_history_hours, minutes / 60)
        else -> stringResource(Res.string.chat_history_days, minutes / 1440)
    }
}

@Composable
private fun HistoryLinkChip(links: List<HistoryLink>) {
    val browser = rememberBrowser()
    var failed by remember { mutableStateOf(false) }
    val unavailable = stringResource(Res.string.chat_history_link_unavailable)
    var expanded by remember { mutableStateOf(false) }
    val first = links.first()
    val label = if (links.size == 1) first.label else stringResource(Res.string.chat_history_plus, first.label, links.size - 1)
    fun openLink(link: HistoryLink) {
        failed = !browser(link.url)
    }
    if (failed) Text(unavailable, color = MaterialTheme.colorScheme.error)
    Box {
        HistoryMetadataChip(HistoryField.Link, label, Modifier.rowAction(role = Role.Button) {
            if (links.size == 1) openLink(first) else expanded = true
        }.padding(horizontal = 6.dp, vertical = 4.dp))
        if (links.size > 1) {
            A13nDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                links.forEach { link ->
                    A13nDropdownMenuItem(
                        text = { Text(listOfNotNull(link.label, link.title).joinToString(" "), maxLines = 2) },
                        onClick = {
                            expanded = false
                            openLink(link)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryMetadataChip(field: HistoryField, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier.widthIn(max = 200.dp).padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryFieldIcon(field)
        Text(
            value,
            style = MaterialTheme.typography.labelSmall,
            color = if (field == HistoryField.Link) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun HistoryFieldIcon(field: HistoryField) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(13.dp)) {
        val unit = size.width / 16
        val stroke = Stroke(1.35f * unit, cap = StrokeCap.Round)
        fun point(x: Number, y: Number) = Offset(x.toFloat() * unit, y.toFloat() * unit)
        fun line(x: Int, y: Int, toX: Int, toY: Int) =
            drawLine(color, point(x, y), point(toX, toY), stroke.width, StrokeCap.Round)
        fun dot(x: Int, y: Int) =
            drawCircle(color, 1.65f * unit, point(x, y), style = stroke)
        fun box(x: Int, y: Int, w: Int, h: Int) = drawRoundRect(
            color, point(x, y), Size(w * unit, h * unit), CornerRadius(1.25f * unit), style = stroke,
        )
        when (field) {
            HistoryField.Branch -> {
                dot(4, 3)
                dot(4, 13)
                dot(12, 4)
                line(4, 5, 4, 11)
                line(5, 9, 11, 6)
            }
            HistoryField.Link -> {
                drawArc(color, 55f, 250f, false, point(2, 7), Size(6 * unit, 6 * unit), style = stroke)
                drawArc(color, -125f, 250f, false, point(8, 3), Size(6 * unit, 6 * unit), style = stroke)
                line(6, 10, 10, 6)
            }
            HistoryField.Project -> {
                box(2, 5, 12, 8)
                line(2, 4, 6, 4)
            }
            HistoryField.Host -> {
                box(2, 3, 12, 8)
                line(8, 11, 8, 14)
                line(5, 14, 11, 14)
            }
            HistoryField.Updated -> {
                drawCircle(color, 5.5f * unit, style = stroke)
                line(8, 5, 8, 8)
                line(8, 8, 11, 8)
            }
        }
    }
}
