package com.saurlax.a13ngo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.ChatControl
import com.saurlax.a13ngo.ui.ControlIcon
import com.saurlax.a13ngo.ui.LocalDesktopUi

@Composable
internal fun A13nNavigationItem(
    icon: ChatControl, text: String, enabled: Boolean = true, active: Boolean = false,
    showChevron: Boolean = false, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val highlight = if (active) Modifier.background(colors.primaryContainer, A13nSize.Default.shape) else Modifier
    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).semantics { selected = active }.then(highlight)
            .rowAction(enabled = enabled, onClick = onClick)
            .heightIn(min = if (LocalDesktopUi.current) A13nSize.Default.height - 2.dp else 48.dp)
            .padding(horizontal = A13nTheme.itemSpacing),
        horizontalArrangement = Arrangement.spacedBy(A13nTheme.itemSpacing), verticalAlignment = Alignment.CenterVertically,
    ) {
        ControlIcon(icon)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (showChevron) ControlIcon(ChatControl.Right, colors.onSurfaceVariant)
    }
}
