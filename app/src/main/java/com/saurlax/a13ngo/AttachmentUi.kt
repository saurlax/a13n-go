package com.saurlax.a13ngo

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
internal fun AttachmentPicker(state: NativeChatState, enabled: Boolean) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_DRAFT_FILES)) {
        state.addFiles(context, it)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        state.addFiles(context, it)
    }
    val capture = remember(state) { mutableStateOf<File?>(null) }
    fun captureUri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.capture", file)
    fun releaseCamera(): File? {
        val file = capture.value ?: return null
        capture.value = null
        context.revokeUriPermission(captureUri(file),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return file
    }
    DisposableEffect(state) { onDispose { releaseCamera()?.delete() } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = releaseCamera() ?: return@rememberLauncherForActivityResult
        if (success && !state.writing && state.attachments.size < MAX_DRAFT_FILES) {
            state.attachments.add(DraftAttachment(file))
        } else file.delete()
    }
    fun launchPicker(action: () -> Unit) {
        expanded = false
        try {
            action()
            return
        } catch (_: ActivityNotFoundException) {
            context.attachmentNotice(R.string.att_unavailable)
        } catch (_: IOException) {
            context.attachmentNotice(R.string.att_read_failed)
        } catch (_: SecurityException) {
            context.attachmentNotice(R.string.att_unavailable)
        }
        releaseCamera()?.delete()
    }
    Box {
        val description = stringResource(R.string.att_add)
        IconButton(onClick = { expanded = true }, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = description }) {
            val color = LocalContentColor.current
            Canvas(Modifier.size(18.dp)) {
                drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), StrokeCap.Round)
                drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        val canAdd = enabled && state.attachments.size < MAX_DRAFT_FILES
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.att_images)) }, enabled = canAdd, onClick = {
                launchPicker { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.att_files)) }, enabled = canAdd, onClick = {
                launchPicker { files.launch(arrayOf("*/*")) }
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.att_camera)) }, enabled = canAdd, onClick = {
                launchPicker {
                    val dir = File(context.cacheDir, "chat-capture").apply { mkdirs() }
                    val file = File.createTempFile("photo-", ".jpg", dir)
                    capture.value = file
                    camera.launch(captureUri(file))
                }
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.att_paste)) }, enabled = enabled, onClick = {
                launchPicker { state.paste(context, context.getSystemService(ClipboardManager::class.java)?.primaryClip) }
            })
        }
    }
}

@Composable
internal fun AttachmentPreviews(state: NativeChatState, api: ChatApi) {
    val attachments = state.attachments
    if (attachments.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Prepare offscreen items as well. Serialize reads to enforce the combined limit.
    val next = attachments.firstOrNull { !it.ready && it.issue == null }
    LaunchedEffect(next) {
        next?.prepare(context, MAX_DRAFT_BYTES - attachments.sumOf { it.size })
    }
    val row = rememberLazyListState()
    val uploading = attachments.indexOfFirst { it.progress != null }
    LaunchedEffect(uploading, attachments.size) {
        if (uploading >= 0) row.scrollToItem(uploading)
        else if (!state.writing && next != null && attachments.isNotEmpty()) row.scrollToItem(attachments.lastIndex)
    }
    LazyRow(Modifier.fillMaxWidth().padding(top = 6.dp), state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(attachments) { attachment ->
            AttachmentChip(attachment, !state.writing, retry = {
                if (attachment.ready) scope.launch { state.retryUpload(api, attachment) }
                else attachment.retryRead()
            }, remove = {
                if (!state.writing && attachments.remove(attachment)) attachment.dispose()
            })
        }
    }
}

@Composable
private fun AttachmentChip(item: DraftAttachment, enabled: Boolean, retry: () -> Unit, remove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = item.name ?: stringResource(R.string.att_file)
    val thumbnail = item.thumbnail
    val issue = item.issue
    var preview by remember(item) { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh) {
        Row(Modifier.padding(start = 8.dp).width(if (issue == null) 222.dp else 272.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (thumbnail != null) {
                Image(thumbnail.asImageBitmap(), stringResource(R.string.chat_image_preview),
                    Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable { preview = true },
                    contentScale = ContentScale.Crop)
            } else if (!item.ready && issue == null) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 8.dp)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                val progress = item.progress
                when {
                    issue != null -> ChatIssueText(issue)
                    progress != null -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    else -> Text(when {
                        item.uploadedId != null -> stringResource(R.string.att_uploaded)
                        item.ready -> Formatter.formatShortFileSize(LocalContext.current, item.size.toLong())
                        else -> stringResource(R.string.att_preparing)
                    }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (issue != null) TextButton(onClick = retry, enabled = enabled) { Text(stringResource(R.string.retry)) }
            val label = stringResource(R.string.att_remove, name)
            IconButton(onClick = remove, enabled = enabled, modifier = Modifier.semantics { contentDescription = label }) {
                Text("×", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    if (preview && thumbnail != null) Dialog(onDismissRequest = { preview = false }) {
        val image by produceState(thumbnail, item) { item.preview()?.let { value = it } }
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(horizontalAlignment = Alignment.End) {
                Image(image.asImageBitmap(), name, Modifier.fillMaxWidth().heightIn(max = 420.dp))
                TextButton(onClick = { preview = false }) { Text(stringResource(android.R.string.ok)) }
            }
        }
    }
}
