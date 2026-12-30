package com.saurlax.a13ngo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class ChatControl(data: String) {
    Model("M12 2L21 7V17L12 22L3 17V7Z M3 7L12 12L21 7 M12 12V22"),
    Key("M14 14A6 6 0 1 0 10 10L3 17V21H7V18H10Z M16 7H17"),
    Agent("M12 3V7 M6 7H18Q21 7 21 10V17Q21 20 18 20H6Q3 20 3 17V10Q3 7 6 7 M9 12V15 M15 12V15"),
    Link("M10 14L14 10 M8 11L5 14A4 4 0 0 0 11 20L14 17 M10 7L13 4A4 4 0 0 1 19 10L16 13"),
    Plug("M8 3V8 M16 3V8 M5 8H19V10A7 7 0 0 1 5 10Z M12 17V21"),
    Calendar("M3 5 H21 V21 H3 Z M3 10 H21 M8 3 V7 M16 3 V7 M8 15 H9 M14 15 H15"),
    Refresh("M20 5V10H15 M20 10A8 8 0 1 0 19.5 15"),
    Usage("M4 19 V12 M12 19 V4 M20 19 V9"),
    Memory("M3 5 Q7 3 12 6 Q17 3 21 5 V20 Q17 18 12 21 Q7 18 3 20 Z M12 6 V21"),
    Back("M20 12 H4 M11 5 L4 12 L11 19"),
    Forward("M4 12 H20 M13 5 L20 12 L13 19"),
    Plus("M12 4 V20 M4 12 H20"),
    Copy("M9 9 H21 V21 H9 Z M15 5 V3 H3 V15 H5"),
    Check("M4 12 L9 17 L20 6"),
    Right("M9 6 L15 12 L9 18"),
    Fast("M14 2 L4 14 H11 L10 22 L20 10 H13 Z"),
    Down("M6 9 L12 15 L18 9"),
    Stop("M6 6 H18 V18 H6 Z"),
    Archive("M3 4 H21 V9 H3 Z M5 9 V20 H19 V9 M10 13 H14"),
    Inbox("M3 14 L6 5 H18 L21 14 V20 H3 Z M3 14 H8 L10 16 H14 L16 14 H21"),
    Draft("M4 3 H15 L20 8 V21 H4 Z M14 3 V9 H20 M8 13 H16 M8 17 H13"),
    Settings("M3 7 H6 M10 7 H21 M6 5 H10 V9 H6 Z M3 17 H14 M18 17 H21 M14 15 H18 V19 H14 Z"),
    Support("M5 3H19Q21 3 21 5V19Q21 21 19 21H5Q3 21 3 19V5Q3 3 5 3Z M15 3V21"),
    Changes("M6 3V11M2 7H10M14 17H22M5 21L19 3"),
    Terminal("M3 4H21V20H3Z M7 9L10 12L7 15 M13 15H17"),
    Browser("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12 M3 12H21 M12 3C6 9 6 15 12 21C18 15 18 9 12 3"),
    Panel("M5 3 H19 Q21 3 21 5 V19 Q21 21 19 21 H5 Q3 21 3 19 V5 Q3 3 5 3 Z M9 3 V21"),
    New("M12 4 H5 Q3 4 3 6 V19 Q3 21 5 21 H18 Q20 21 20 19 V12 M10 11 L18.5 2.5 L21.5 5.5 L13 14 L9 15 Z"),
    Search("M17 17 L22 22 M18.5 10.5 A8 8 0 1 1 2.5 10.5 A8 8 0 1 1 18.5 10.5"),
    Folder("M2 7 Q2 5 4 5 H9 L12 8 H20 Q22 8 22 10 V18 Q22 20 20 20 H4 Q2 20 2 18 Z"),
    Send("M12 20 V4 M5 11 L12 4 L19 11"),
    Close("M6 6 L18 18 M6 18 L18 6");

    val path = PathParser().parsePathString(data).toPath()
}

@Composable
fun ControlIcon(icon: ChatControl, tint: Color = LocalContentColor.current, size: androidx.compose.ui.unit.Dp = if (LocalDesktopUi.current) 16.dp else 18.dp) {
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24, pivot = Offset.Zero) {
            drawPath(icon.path, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun PanelButton(label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(40.dp).semantics { contentDescription = label }) {
        ControlIcon(ChatControl.Panel)
    }
}

@Composable
fun ActionIcon(icon: ChatControl, label: String, enabled: Boolean = true, click: () -> Unit) {
    IconButton(click, Modifier.size(if (LocalDesktopUi.current) 30.dp else 34.dp).semantics { contentDescription = label }, enabled = enabled) {
        ControlIcon(icon)
    }
}
