package com.saurlax.a13ngo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

internal class WindowTitleBar(val leadingInset: Dp, val controlsHeight: Dp, val dragArea: @Composable () -> Unit)
internal val LocalWindowTitleBar = staticCompositionLocalOf<WindowTitleBar?> { null }

internal val WorkspaceHeaderHeight = 50.dp

@Composable
internal fun WorkspaceHeader(leading: Boolean, draggable: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val bar = LocalWindowTitleBar.current
    val start = if (leading && bar != null) maxOf(8.dp, bar.leadingInset) else 8.dp
    val controlsHeight = bar?.controlsHeight ?: WorkspaceHeaderHeight
    Box(Modifier.fillMaxWidth().height(maxOf(38.dp, controlsHeight))) {
        if (draggable) bar?.dragArea?.invoke()
        Row(
            Modifier.fillMaxWidth().height(controlsHeight).padding(start = start, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bar == null) content()
            else CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) { content() }
        }
    }
}

@Composable
internal fun HistoryNavigation(state: WorkbenchState, onNavigate: () -> Unit = {}) {
    ActionIcon(ChatControl.Back, stringResource(Res.string.mobile_back), state.canBack) { state.move(true); onNavigate() }
    ActionIcon(ChatControl.Forward, stringResource(Res.string.nav_forward), state.canForward) { state.move(false); onNavigate() }
}
