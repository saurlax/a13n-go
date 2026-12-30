package com.saurlax.a13ngo

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.saurlax.a13ngo.ui.ConfirmSharedContent

private data class SharedContent(val text: String, val files: List<Uri>)

private fun ClipData.textItems(): String = (0 until itemCount).mapNotNull { getItemAt(it).text?.toString() }
    .joinToString("\n")

private fun ClipData.fileItems(): List<Uri> = (0 until itemCount).mapNotNull { getItemAt(it).uri }

internal fun Context.attachmentNotice(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

internal fun AndroidAttachments.addFiles(context: Context, files: List<Uri>): Boolean {
    if (writing) return false
    if (attachments.size + files.size > MAX_DRAFT_FILES) {
        context.attachmentNotice(R.string.att_limits)
        return false
    }
    if (files.any { !context.canImport(it) }) {
        context.attachmentNotice(R.string.att_read_failed)
        return false
    }
    attachments.addAll(files.map { DraftAttachment(it) })
    return true
}

internal fun AndroidAttachments.paste(context: Context, clip: ClipData?) {
    // Never coerce URIs to text: that can implicitly open a provider.
    val files = clip?.fileItems().orEmpty()
    val text = clip?.textItems().orEmpty()
    if (files.isEmpty() && text.isBlank()) {
        context.attachmentNotice(R.string.att_clip_empty)
    } else if (addFiles(context, files) && text.isNotBlank()) {
        append(text)
    }
}

@Suppress("DEPRECATION")
private fun Intent.sharedContent(): SharedContent? {
    val streams: List<Parcelable?> = if (action == Intent.ACTION_SEND_MULTIPLE) {
        getParcelableArrayListExtra<Parcelable>(Intent.EXTRA_STREAM).orEmpty()
    } else {
        listOfNotNull(getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM))
    }
    if (streams.any { it !is Uri }) return null
    val files = streams.filterIsInstance<Uri>().ifEmpty { clipData?.fileItems().orEmpty() }
    val text = getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        ?: getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)?.joinToString("\n")
        ?: clipData?.textItems().orEmpty()
    return SharedContent(text, files).takeIf { text.isNotBlank() || files.isNotEmpty() }
}

internal class IncomingShares {
    private var pending by mutableStateOf<SharedContent?>(null)

    fun receive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val content = try {
            intent.sharedContent()?.takeIf { it.files.all(context::canImport) }
        } catch (_: RuntimeException) {
            // An exported activity may receive malformed parcelables.
            null
        }
        when {
            content == null -> context.attachmentNotice(R.string.att_read_failed)
            content.files.size > MAX_DRAFT_FILES -> context.attachmentNotice(R.string.att_limits)
            else -> {
                pending = content
                context.attachmentNotice(R.string.att_choose)
            }
        }
    }

    @Composable
    fun Confirm(session: com.saurlax.a13ngo.ui.ChatSession, workspaceLabel: String, openChat: () -> Unit) {
        val content = pending ?: return
        val state = session.attachments as AndroidAttachments
        val full = content.files.size + state.attachments.size > MAX_DRAFT_FILES
        ConfirmSharedContent(
            workspaceLabel, session.selected?.title ?: session.selected?.id, content.text, content.files.size,
            full, dismiss = { pending = null },
        ) {
            if (content !== pending || session.busy || full) return@ConfirmSharedContent
            pending = null
            openChat()
            state.append(content.text)
            state.attachments.addAll(content.files.map { DraftAttachment(it) })
        }
    }
}
