package com.saurlax.a13ngo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Apply before content padding so the state layer includes the row's insets.
@Composable
internal fun Modifier.rowAction(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = Role.Button,
    radius: Dp = 8.dp,
    onClick: () -> Unit,
): Modifier {
    if (!enabled) return this
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val alpha = when {
        pressed -> .10f
        focused -> .08f
        hovered -> .05f
        else -> 0f
    }
    val ink = MaterialTheme.colorScheme.onSurface
    return clip(RoundedCornerShape(radius))
        .drawWithContent {
            drawContent()
            if (alpha > 0f) drawRect(ink.copy(alpha = alpha))
        }
        .clickable(source, indication = null, onClickLabel = onClickLabel, role = role, onClick = onClick)
}
