package com.saurlax.a13ngo.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

internal val LocalDesktopUi = staticCompositionLocalOf { false }

private val a13nLightColors = lightColorScheme(
    primary = Color(0xFF16171A), onPrimary = Color.White, primaryContainer = Color(0xFFF0F0F2), onPrimaryContainer = Color(0xFF16171A),
    background = Color.White, onBackground = Color(0xFF16171A), surface = Color.White, onSurface = Color(0xFF16171A),
    surfaceVariant = Color(0xFFF7F7F8), onSurfaceVariant = Color(0xFF696C74), outlineVariant = Color(0xFFDCDDE1),
)
private val a13nDarkColors = darkColorScheme(
    primary = Color(0xFFECECEE), onPrimary = Color(0xFF16171A), primaryContainer = Color(0xFF28292C), onPrimaryContainer = Color(0xFFECECEE),
    background = Color(0xFF111214), onBackground = Color(0xFFECECEE), surface = Color(0xFF111214), onSurface = Color(0xFFECECEE),
    surfaceVariant = Color(0xFF0C0D0F), onSurfaceVariant = Color(0xFF979AA2), outlineVariant = Color(0xFF38393D),
)

fun a13nGoColors(dark: Boolean) = if (dark) a13nDarkColors else a13nLightColors

@Composable
fun A13nGoTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = a13nGoColors(dark), content = content)
}

@Composable
fun A13nGoStarting() = WorkspaceStatus(stringResource(Res.string.starting), busy = true)

@Composable
fun A13nGoStartupError(message: String) = WorkspaceStatus(stringResource(Res.string.local_failed), details = message)
