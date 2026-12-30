package com.saurlax.a13ngo.ui.workspace

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.LocalDesktopUi

@Composable
internal fun WorkspaceSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    if (!LocalDesktopUi.current) {
        Switch(checked, onCheckedChange, enabled = enabled)
        return
    }
    val colors = MaterialTheme.colorScheme
    val offset by animateDpAsState(if (checked) 10.dp else 0.dp, tween(120))
    val action = if (onCheckedChange == null) Modifier
        else Modifier.switchAction(checked, enabled, onCheckedChange)
    Box(action.height(32.dp).widthIn(min = if (onCheckedChange == null) 26.dp else 32.dp)
        .alpha(if (enabled) 1f else .38f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(26.dp, 16.dp).background(if (checked) colors.primary else colors.outlineVariant, CircleShape)
            .padding(1.dp)) {
            Box(Modifier.offset(x = offset).size(14.dp).background(if (checked) colors.onPrimary else colors.surface, CircleShape))
        }
    }
}

@Composable
internal fun Modifier.switchAction(checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit): Modifier {
    if (!LocalDesktopUi.current) return toggleable(checked, enabled, Role.Switch, onValueChange = change)
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val focus = if (focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard) {
        Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
    } else Modifier
    return then(focus).toggleable(checked, interactionSource = source, indication = null,
        enabled = enabled, role = Role.Switch, onValueChange = change)
}
