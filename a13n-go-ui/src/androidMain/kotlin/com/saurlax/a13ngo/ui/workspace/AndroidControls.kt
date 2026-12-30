package com.saurlax.a13ngo.ui.workspace

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

internal actual val horizontalResizeIcon: PointerIcon = PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)

@Composable
internal fun WorkspaceBackHandler(enabled: Boolean = true, onBack: () -> Unit) = BackHandler(enabled, onBack)

internal fun secureDialogProperties(defaultWidth: Boolean) =
    DialogProperties(usePlatformDefaultWidth = defaultWidth, securePolicy = SecureFlagPolicy.SecureOn)

@Composable
internal fun fileSize(bytes: Long) = Formatter.formatFileSize(LocalContext.current, bytes)

@Composable
internal fun rememberBrowser(returned: () -> Unit = {}): (String) -> Boolean {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { returned() }
    return { url ->
        try {
            launcher.launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}

@Composable
internal fun rememberShareDelivery(): ShareDelivery {
    val context = LocalContext.current
    return ShareDelivery(copy = { link ->
        val clip = ClipData.newPlainText(null, link)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }, send = { link ->
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
        context.startActivity(Intent.createChooser(send, null))
    })
}

internal fun monotonicMillis() = android.os.SystemClock.elapsedRealtime()

internal fun decodeAttachment(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) throw ChatRequestException()
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2048) options.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap() ?: throw ChatRequestException()
}

@Composable
internal fun rememberHistoryDisplay(): HistoryDisplay {
    val prefs = LocalContext.current.getSharedPreferences("conversation_display", Context.MODE_PRIVATE)
    return androidx.compose.runtime.remember(prefs) {
        HistoryDisplay(object : HistoryPreferences {
            override var grouping: HistoryGrouping
                get() = HistoryGrouping.entries.find { it.name == prefs.getString("grouping", null) } ?: HistoryGrouping.Projects
                set(value) { prefs.edit().putString("grouping", value.name).apply() }
            override var fields: Set<HistoryField>
                get() = prefs.getStringSet("metadata", emptySet()).orEmpty().let { stored ->
                    HistoryField.entries.filter { it.name in stored }.toSet()
                }
                set(value) { prefs.edit().putStringSet("metadata", value.map { it.name }.toSet()).apply() }
            override fun order(group: String): List<String> {
                val ids = org.json.JSONArray(prefs.getString("order:$group", "[]"))
                return List(ids.length()) { ids.getString(it) }
            }
            override fun saveOrder(group: String, ids: List<String>) {
                prefs.edit().putString("order:$group", org.json.JSONArray(ids).toString()).apply()
            }
        })
    }
}

internal fun parseDecisionValue(input: String): Any? {
    if (input.isBlank()) return null
    val wrapped = "[$input]"
    return try {
        android.util.JsonReader(wrapped.reader()).use { reader ->
            reader.beginArray()
            if (!reader.hasNext()) return null
            reader.skipValue()
            if (reader.hasNext()) return null
            reader.endArray()
            if (reader.peek() != android.util.JsonToken.END_DOCUMENT) return null
        }
        org.json.JSONArray(wrapped).get(0)
    } catch (_: java.io.IOException) {
        null
    } catch (_: org.json.JSONException) {
        null
    }
}
