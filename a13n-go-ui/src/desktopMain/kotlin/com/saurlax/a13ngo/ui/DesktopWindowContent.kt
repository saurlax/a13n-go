package com.saurlax.a13ngo.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState

private val desktopTypography = Typography().run {
    copy(
        bodyLarge = bodyLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
        titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 28.sp),
        titleMedium = titleMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    )
}

@Composable
fun FrameWindowScope.DesktopWindowContent(state: WindowState, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDesktopUi provides true, LocalMinimumInteractiveComponentSize provides 32.dp) {
        MaterialTheme(typography = desktopTypography) {
            DesktopTitleBar(state, content)
        }
    }
}

@Composable
private fun FrameWindowScope.DesktopTitleBar(state: WindowState, content: @Composable () -> Unit) {
    if (!System.getProperty("os.name").startsWith("Mac")) {
        content()
        return
    }
    DisposableEffect(window) {
        // Keep the decorated NSWindow so traffic lights, resizing and full screen stay native.
        window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
        window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
        onDispose {}
    }
    val nativeHeight = remember { System.getProperty("a13n.mac.toolbarHeight")?.toInt()?.dp }
    val doubleClickAction = remember { System.getProperty("a13n.mac.doubleClick", "Zoom") }
    val fullscreen = state.placement == WindowPlacement.Fullscreen
    val bar = remember(window, fullscreen) {
        // Plain JVM launches from the IDE have no NSToolbar.
        WindowTitleBar(
            leadingInset = if (fullscreen) 0.dp else 76.dp,
            controlsHeight = if (fullscreen) 38.dp else nativeHeight ?: 28.dp,
        ) {
            if (!fullscreen) WindowDraggableArea(Modifier.fillMaxSize().pointerInput(state) {
                detectTapGestures(onDoubleTap = {
                    when (doubleClickAction) {
                        "Minimize" -> state.isMinimized = true
                        "None" -> Unit
                        else -> state.placement = if (state.placement == WindowPlacement.Maximized)
                            WindowPlacement.Floating else WindowPlacement.Maximized
                    }
                })
            })
        }
    }
    CompositionLocalProvider(LocalWindowTitleBar provides bar, content = content)
}
