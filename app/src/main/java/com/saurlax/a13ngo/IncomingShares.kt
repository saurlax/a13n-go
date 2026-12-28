package com.saurlax.a13ngo

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow

private data class SharedContent(val text: String, val files: List<Uri>)

private fun ClipData.textItems(): String = (0 until itemCount).mapNotNull { getItemAt(it).text?.toString() }
    .joinToString("\n")

private fun ClipData.fileItems(): List<Uri> = (0 until itemCount).mapNotNull { getItemAt(it).uri }

internal fun Context.attachmentNotice(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

internal fun NativeChatState.addFiles(context: Context, files: List<Uri>): Boolean {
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

internal fun NativeChatState.paste(context: Context, clip: ClipData?) {
    // Never coerce URIs to text: that can implicitly open a provider.
    val files = clip?.fileItems().orEmpty()
    val text = clip?.textItems().orEmpty()
    if (files.isEmpty() && text.isBlank()) {
        context.attachmentNotice(R.string.att_clip_empty)
    } else if (addFiles(context, files) && text.isNotBlank()) {
        draft = if (draft.isBlank()) text else "$draft\n$text"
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
    fun Confirm(state: NativeChatState, workspaceLabel: String, openChat: () -> Unit) {
        val content = pending ?: return
        val full = content.files.size + state.attachments.size > MAX_DRAFT_FILES
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.att_confirm)) },
            text = {
                Column {
                    Text(workspaceLabel, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.att_destination, state.selected?.title ?: state.selected?.id
                        ?: stringResource(R.string.att_new)))
                    if (content.text.isNotBlank()) Text(content.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (content.files.isNotEmpty()) Text(stringResource(R.string.att_files_count, content.files.size))
                    Text(stringResource(R.string.att_manual))
                    if (full) ChatIssueText(ChatIssue(R.string.att_limits))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !state.writing && !state.changingModel && !full,
                    onClick = {
                        if (content !== pending || state.writing || state.changingModel || full) return@TextButton
                        pending = null
                        openChat()
                        state.appendShare(content.text, content.files.map { DraftAttachment(it) })
                    },
                ) { Text(stringResource(R.string.att_add_draft)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}
