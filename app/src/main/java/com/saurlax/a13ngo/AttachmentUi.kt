package com.saurlax.a13ngo

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.saurlax.a13ngo.ui.AttachmentChip
import com.saurlax.a13ngo.ui.AttachmentMenu
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
internal fun AttachmentPicker(state: AndroidAttachments, enabled: Boolean) {
    val context = LocalContext.current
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
    AttachmentMenu(
        enabled, state.attachments.size < MAX_DRAFT_FILES,
        photos = { launchPicker { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
        files = { launchPicker { files.launch(arrayOf("*/*")) } },
        camera = {
            launchPicker {
                val dir = File(context.cacheDir, "chat-capture").apply { mkdirs() }
                val file = File.createTempFile("photo-", ".jpg", dir)
                capture.value = file
                camera.launch(captureUri(file))
            }
        },
        paste = { launchPicker { state.paste(context, context.getSystemService(ClipboardManager::class.java)?.primaryClip) } },
    )
}

@Composable
internal fun AttachmentPreviews(state: AndroidAttachments, api: ChatApi) {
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
            val issue = attachment.issue
            androidx.compose.runtime.key(attachment) {
                AttachmentChip(
                    name = attachment.name ?: stringResource(R.string.att_file),
                    size = Formatter.formatShortFileSize(context, attachment.size.toLong()),
                    uploaded = attachment.uploadedId != null, enabled = !state.writing,
                    ready = attachment.ready, progress = attachment.progress,
                    thumbnail = remember(attachment.thumbnail) { attachment.thumbnail?.asImageBitmap() },
                    previewImage = { attachment.preview()?.asImageBitmap() },
                    issue = if (issue == null) null else ({ ChatIssueText(issue) }),
                    retry = {
                        if (attachment.ready) scope.launch { state.retryUpload(api, attachment) }
                        else attachment.retryRead()
                    },
                    remove = {
                        if (!state.writing && attachments.remove(attachment)) attachment.dispose()
                    },
                )
            }
        }
    }
}

internal class AndroidAttachments(
    private val api: ChatApi,
    val append: (String) -> Unit,
    private val busy: () -> Boolean,
) : com.saurlax.a13ngo.ui.DraftAttachments {
    val attachments = androidx.compose.runtime.mutableStateListOf<DraftAttachment>()
    private var thread: String? = null
    private var retrying by mutableStateOf(false)
    val writing get() = busy() || retrying
    override val names get() = attachments.map { it.name ?: "attachment" }
    override val ready get() = !retrying && attachments.all { it.ready }

    @Composable
    override fun Picker(enabled: Boolean) = AttachmentPicker(this, enabled && !retrying)

    @Composable
    override fun Previews() = AttachmentPreviews(this, api)

    override suspend fun upload(id: String): List<String>? {
        thread = id
        return attachments.map { it.upload(api, id) ?: return null }
    }

    suspend fun retryUpload(api: ChatApi, item: DraftAttachment) {
        val id = thread ?: return
        if (writing || item !in attachments || item.uploadedId != null) return
        retrying = true
        try { item.upload(api, id) } finally { retrying = false }
    }

    override fun dispose() {
        attachments.forEach { it.dispose() }
        attachments.clear()
    }
}
