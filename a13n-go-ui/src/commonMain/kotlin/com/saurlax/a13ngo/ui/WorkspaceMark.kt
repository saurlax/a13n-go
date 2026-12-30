package com.saurlax.a13ngo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

// Vector paths and viewBox from a13n-ui/src/brand/a13n-logo.svg.
private val outline = PathParser().parsePathString(
    """
    M 433,236 L 591,236 Q 607,236 607,252 L 607,772 Q 607,788 591,788 L 433,788 Q 417,788 417,772 L 417,252 Q 417,236 433,236 Z
    M 711.5,305.6 L 790.5,442.4 Q 798.5,456.3 784.7,464.3 L 334.3,724.3 Q 320.5,732.3 312.5,718.4 L 233.5,581.6 Q 225.5,567.7 239.3,559.7 L 689.7,299.7 Q 703.5,291.7 711.5,305.6 Z
    M 233.5,442.4 L 312.5,305.6 Q 320.5,291.7 334.3,299.7 L 784.7,559.7 Q 798.5,567.7 790.5,581.6 L 711.5,718.4 Q 703.5,732.3 689.7,724.3 L 239.3,464.3 Q 225.5,456.3 233.5,442.4 Z
    """.trimIndent(),
).toPath()

private val cutout = PathParser().parsePathString(
    """
    M 475,312 L 549,312 Q 556,312 556,319 L 556,705 Q 556,712 549,712 L 475,712 Q 468,712 468,705 L 468,319 Q 468,312 475,312 Z
    M 666.7,380 L 703.7,444 Q 707.2,450.1 701.1,453.6 L 366.9,646.6 Q 360.8,650.1 357.3,644 L 320.3,580 Q 316.8,573.9 322.9,570.4 L 657.1,377.4 Q 663.2,373.9 666.7,380 Z
    M 320.3,444 L 357.3,380 Q 360.8,373.9 366.9,377.4 L 701.1,570.4 Q 707.2,573.9 703.7,580 L 666.7,644 Q 663.2,650.1 657.1,646.6 L 322.9,453.6 Q 316.8,450.1 320.3,444 Z
    """.trimIndent(),
).toPath()

@Composable
internal fun WorkspaceMark(modifier: Modifier = Modifier.size(26.dp)) {
    Canvas(modifier) {
        scale(size.width / 690f, pivot = Offset.Zero) {
            translate(-194f, -190f) {
                translate(54f, 46f) { drawPath(outline, Color(0xFF3730A3)) }
                drawPath(outline, Color(0xFF4F46E5))
                drawPath(cutout, Color(0xFFFBFBFD))
            }
        }
    }
}
