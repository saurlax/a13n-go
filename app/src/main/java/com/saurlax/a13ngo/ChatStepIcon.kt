package com.saurlax.a13ngo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal enum class ChatStepIcon { Thought, File, Edit, Search, Terminal, Web, Work, Desktop, Thread, Tool }

internal fun chatStepIcon(name: String?): ChatStepIcon = when {
    name == null -> ChatStepIcon.Tool
    name.startsWith("shell_") || name == "run_command" || name == "run_program" -> ChatStepIcon.Terminal
    name.startsWith("computer_") || name.startsWith("browser_") -> ChatStepIcon.Desktop
    name.startsWith("note_") || name.startsWith("task_") || name.startsWith("todo_") -> ChatStepIcon.Work
    name.endsWith("_thread") || name == "send_thread_message" || name == "create_worker" -> ChatStepIcon.Thread
    else -> when (name) {
        "view", "read_file" -> ChatStepIcon.File
        "edit", "multi_edit", "write", "write_file", "apply_patch" -> ChatStepIcon.Edit
        "ls", "glob", "grep", "search_files" -> ChatStepIcon.Search
        "search", "web_search", "websearch", "search_query", "fetch", "scrape", "crawl", "download" -> ChatStepIcon.Web
        else -> ChatStepIcon.Tool
    }
}

@Composable
internal fun ChatStepGlyph(icon: ChatStepIcon) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(16.dp)) {
        val unit = size.width / 16
        val stroke = Stroke(1.3f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x: Float, y: Float, endX: Float, endY: Float) =
            drawLine(color, point(x, y), point(endX, endY), stroke.width, StrokeCap.Round)
        fun box(x: Float, y: Float, w: Float, h: Float) =
            drawRoundRect(color, point(x, y), Size(w * unit, h * unit), CornerRadius(1.5f * unit), style = stroke)
        fun circle(x: Float, y: Float, r: Float) = drawCircle(color, r * unit, point(x, y), style = stroke)
        fun polyline(vararg coords: Int, closed: Boolean = false) {
            val path = Path().apply {
                moveTo(coords[0] * unit, coords[1] * unit)
                for (i in 2 until coords.size step 2) lineTo(coords[i] * unit, coords[i + 1] * unit)
                if (closed) close()
            }
            drawPath(path, color, style = stroke)
        }
        when (icon) {
            ChatStepIcon.Thought -> polyline(8, 1, 10, 6, 15, 8, 10, 10, 8, 15, 6, 10, 1, 8, 6, 6, closed = true)
            ChatStepIcon.File -> {
                polyline(4, 2, 9, 2, 12, 5, 12, 14, 4, 14, closed = true)
                polyline(9, 2, 9, 5, 12, 5)
                line(6f, 8f, 10f, 8f)
                line(6f, 11f, 10f, 11f)
            }
            ChatStepIcon.Edit -> polyline(3, 10, 10, 3, 13, 6, 6, 13, 2, 14, closed = true)
            ChatStepIcon.Search -> {
                circle(7f, 7f, 4f)
                line(10f, 10f, 13.5f, 13.5f)
            }
            ChatStepIcon.Terminal -> {
                box(1.5f, 3f, 13f, 10f)
                polyline(4, 6, 6, 8, 4, 10)
                line(8f, 10f, 11.5f, 10f)
            }
            ChatStepIcon.Web -> {
                circle(8f, 8f, 6f)
                drawOval(color, point(5.5f, 2f), Size(5f * unit, 12f * unit), style = stroke)
                line(2f, 8f, 14f, 8f)
            }
            ChatStepIcon.Work -> {
                polyline(2, 5, 3, 6, 5, 4)
                polyline(2, 11, 3, 12, 5, 10)
                line(7f, 5f, 14f, 5f)
                line(7f, 11f, 14f, 11f)
            }
            ChatStepIcon.Desktop -> {
                box(2f, 2.5f, 12f, 9f)
                line(8f, 11.5f, 8f, 14f)
                line(5f, 14f, 11f, 14f)
            }
            ChatStepIcon.Thread -> polyline(2, 3, 14, 3, 14, 11, 7, 11, 4, 14, 4, 11, 2, 11, closed = true)
            ChatStepIcon.Tool -> {
                polyline(5, 5, 2, 8, 5, 11)
                polyline(11, 5, 14, 8, 11, 11)
                line(9.4f, 4.5f, 6.6f, 11.5f)
            }
        }
    }
}
