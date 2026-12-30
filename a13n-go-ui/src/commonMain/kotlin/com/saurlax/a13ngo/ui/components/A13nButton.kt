package com.saurlax.a13ngo.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.LocalDesktopUi

@Composable
internal fun A13nButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    outlined: Boolean = false, size: A13nSize = A13nSize.Default,
    colors: ButtonColors = if (outlined) ButtonDefaults.outlinedButtonColors() else ButtonDefaults.buttonColors(),
    mobilePadding: PaddingValues = ButtonDefaults.ContentPadding, content: @Composable RowScope.() -> Unit,
) {
    val desktop = LocalDesktopUi.current
    val bounds = if (desktop) modifier.heightIn(min = size.height) else modifier
    val shape = if (desktop) size.shape else ButtonDefaults.shape
    val padding = if (desktop) size.padding else mobilePadding
    if (outlined) OutlinedButton(onClick, bounds, enabled, shape, colors = colors, contentPadding = padding, content = content)
    else Button(onClick, bounds, enabled, shape, colors = colors, contentPadding = padding, content = content)
}

@Composable
internal fun A13nTextButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    size: A13nSize = A13nSize.Compact, colors: ButtonColors = ButtonDefaults.textButtonColors(),
    mobilePadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val desktop = LocalDesktopUi.current
    TextButton(
        onClick, if (desktop) modifier.heightIn(min = size.height) else modifier, enabled,
        shape = if (desktop) size.shape else ButtonDefaults.textShape, colors = colors,
        contentPadding = if (desktop) size.padding else mobilePadding, content = content,
    )
}

@Composable
internal fun A13nIconButton(
    label: String, onClick: () -> Unit, enabled: Boolean = true, size: A13nSize = A13nSize.Compact,
    modifier: Modifier = Modifier, content: @Composable () -> Unit,
) {
    val bounds = modifier.semantics { contentDescription = label }
    if (LocalDesktopUi.current && size == A13nSize.Small) {
        val action = if (enabled) Modifier.rowAction(radius = size.radius, onClick = onClick)
            else Modifier.semantics { disabled() }
        Box(bounds.size(size.height).then(action), contentAlignment = Alignment.Center) { content() }
    } else {
        IconButton(onClick, bounds.size(if (LocalDesktopUi.current) size.height else 34.dp), enabled = enabled, content = content)
    }
}
