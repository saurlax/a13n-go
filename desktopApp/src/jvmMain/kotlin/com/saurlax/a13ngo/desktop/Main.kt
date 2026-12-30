package com.saurlax.a13ngo.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.saurlax.a13ngo.hui.HuiEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun main() = application {
    var open by remember { mutableStateOf(true) }
    val runtime = remember { DesktopRuntime() }
    val browser = remember { JavaFxBrowser() }
    var endpoint by remember { mutableStateOf<HuiEndpoint?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            browser.dispose()
            runtime.close()
        }
    }

    LaunchedEffect(runtime) {
        runCatching { withContext(Dispatchers.IO) { runtime.start() } }
            .onSuccess { endpoint = it }
            .onFailure { error = it.message ?: it::class.simpleName }
    }

    if (!open) return@application

    Window(
        onCloseRequest = { open = false },
        title = "a13n Go — Local HUI",
    ) {
        MaterialTheme {
            Surface(Modifier.fillMaxSize()) {
                when {
                    endpoint != null -> {
                        SwingPanel(
                            modifier = Modifier.fillMaxSize(),
                            factory = { browser.panel },
                            update = { browser.load(endpoint!!.browserUrl) },
                        )
                    }
                    error != null -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Failed to start local Harness UI: $error")
                        }
                    }
                    else -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Starting local Harness UI…")
                        }
                    }
                }
            }
        }
    }
}
