package com.saurlax.a13ngo.ui.workspace

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
        else Modifier.toggleable(checked, enabled, Role.Switch, onValueChange = onCheckedChange)
    Box(action.height(32.dp).widthIn(min = if (onCheckedChange == null) 26.dp else 32.dp)
        .alpha(if (enabled) 1f else .38f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(26.dp, 16.dp).background(if (checked) colors.primary else colors.outlineVariant, CircleShape)
            .padding(1.dp)) {
            Box(Modifier.offset(x = offset).size(14.dp).background(if (checked) colors.onPrimary else colors.surface, CircleShape))
        }
    }
}
