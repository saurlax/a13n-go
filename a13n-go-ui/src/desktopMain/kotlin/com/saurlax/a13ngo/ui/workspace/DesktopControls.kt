package com.saurlax.a13ngo.ui.workspace

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.window.DialogProperties
import java.awt.Cursor
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.IOException
import java.net.URI

internal actual val horizontalResizeIcon: PointerIcon = PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR))

internal fun secureDialogProperties(defaultWidth: Boolean) = DialogProperties(usePlatformDefaultWidth = defaultWidth)

internal fun fileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KiB".format(bytes / 1024.0)
    else -> "%.1f MiB".format(bytes / (1024.0 * 1024))
}

@Composable
internal fun rememberBrowser(returned: () -> Unit = {}): (String) -> Boolean {
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused && waiting) {
            waiting = false
            returned()
        }
    }
    return { url ->
        try {
            Desktop.getDesktop().browse(URI(url))
            waiting = true
            true
        } catch (_: IOException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
    }
}

@Composable
internal fun rememberShareDelivery() = ShareDelivery(copy = {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(it), null)
})

internal fun monotonicMillis() = System.nanoTime() / 1_000_000

internal fun decodeAttachment(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap {
    val input = javax.imageio.stream.MemoryCacheImageInputStream(bytes.inputStream())
    return input.use {
        val reader = javax.imageio.ImageIO.getImageReaders(it).asSequence().firstOrNull() ?: throw ChatRequestException()
        try {
            reader.input = it
            val step = ((maxOf(reader.getWidth(0), reader.getHeight(0)) - 1) / 2048 + 1).coerceAtLeast(1)
            reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }).toComposeImageBitmap()
        } finally { reader.dispose() }
    }
}

@Composable
internal fun WorkspaceBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val back = LocalDesktopBack.current
    val action by rememberUpdatedState(onBack)
    DisposableEffect(back, enabled) {
        val handler = { action() }
        if (enabled) back?.add(handler)
        onDispose { back?.remove(handler) }
    }
}

@Composable
internal fun rememberHistoryDisplay() = remember {
    HistoryDisplay(object : HistoryPreferences {
        override var grouping = HistoryGrouping.Projects
        override var fields = emptySet<HistoryField>()
        override fun order(group: String) = emptyList<String>()
        override fun saveOrder(group: String, ids: List<String>) = Unit
    })
}

internal fun parseDecisionValue(input: String): Any? = try {
    val values = org.json.JSONArray("[$input]", org.json.JSONParserConfiguration().withStrictMode())
    if (values.length() == 1) values.get(0) else null
} catch (_: org.json.JSONException) {
    null
}
