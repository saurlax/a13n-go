package com.saurlax.a13ngo.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.LocalDesktopUi

@Composable
internal fun A13nDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded, onDismissRequest, modifier, offset,
        shape = if (LocalDesktopUi.current) A13nTheme.menuShape else RoundedCornerShape(12.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        content = content,
    )
}

@Composable
internal fun A13nDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    if (!LocalDesktopUi.current) {
        DropdownMenuItem(text, onClick, modifier, leadingIcon, trailingIcon, enabled)
        return
    }
    val ink = MaterialTheme.colorScheme.onSurface
    CompositionLocalProvider(LocalContentColor provides if (enabled) ink else ink.copy(alpha = .38f)) {
        Row(
            modifier.widthIn(min = 128.dp, max = 320.dp).fillMaxWidth().padding(horizontal = 4.dp)
                .then(if (enabled) Modifier.rowAction(radius = A13nSize.Small.radius, onClick = onClick) else Modifier.semantics { disabled() })
                .heightIn(min = A13nSize.Default.height).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            leadingIcon?.invoke()
            Box(Modifier.weight(1f)) { ProvideTextStyle(MaterialTheme.typography.bodyMedium, text) }
            trailingIcon?.invoke()
        }
    }
}
