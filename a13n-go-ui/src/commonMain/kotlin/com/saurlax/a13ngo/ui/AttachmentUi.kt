package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.components.A13nDropdownMenu
import com.saurlax.a13ngo.ui.components.A13nDropdownMenuItem
import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun AttachmentMenu(
    enabled: Boolean, hasRoom: Boolean, photos: () -> Unit, files: () -> Unit, camera: () -> Unit, paste: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ActionIcon(ChatControl.Plus, stringResource(Res.string.att_add), enabled) { expanded = true }
        A13nDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val options = listOf(Res.string.att_images to photos, Res.string.att_files to files,
                Res.string.att_camera to camera, Res.string.att_paste to paste)
            options.forEach { (label, action) ->
                A13nDropdownMenuItem(text = { Text(stringResource(label)) }, enabled = enabled && (hasRoom || label == Res.string.att_paste),
                    onClick = { expanded = false; action() })
            }
        }
    }
}

@Composable
fun AttachmentChip(
    name: String, size: String, uploaded: Boolean, enabled: Boolean, remove: () -> Unit,
    ready: Boolean = true, progress: Float? = null, thumbnail: ImageBitmap? = null,
    previewImage: suspend () -> ImageBitmap? = { null },
    issue: (@Composable () -> Unit)? = null, retry: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var preview by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceVariant) {
        Row(Modifier.padding(start = 8.dp).width(if (issue == null) 222.dp else 272.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (thumbnail != null) {
                Image(thumbnail, stringResource(Res.string.chat_image_preview),
                    Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable { preview = true },
                    contentScale = ContentScale.Crop)
            } else if (!ready && issue == null) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 8.dp)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                when {
                    issue != null -> issue()
                    progress != null -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    else -> Text(when {
                        uploaded -> stringResource(Res.string.att_uploaded)
                        ready -> size
                        else -> stringResource(Res.string.att_preparing)
                    }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (issue != null && retry != null) A13nTextButton(onClick = retry, enabled = enabled) { Text(stringResource(Res.string.retry)) }
            val label = stringResource(Res.string.att_remove, name)
            ActionIcon(ChatControl.Close, label, enabled, remove)
        }
    }
    if (preview && thumbnail != null) Dialog(onDismissRequest = { preview = false }) {
        val image by produceState(thumbnail, thumbnail) { previewImage()?.let { value = it } }
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(horizontalAlignment = Alignment.End) {
                Image(image, name, Modifier.fillMaxWidth().heightIn(max = 420.dp))
                A13nTextButton(onClick = { preview = false }) { Text(stringResource(Res.string.action_ok)) }
            }
        }
    }
}

@Composable
fun ConfirmSharedContent(
    workspaceLabel: String, destination: String?, text: String, fileCount: Int,
    full: Boolean, dismiss: () -> Unit, confirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.att_confirm)) },
        text = {
            Column {
                Text(workspaceLabel, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(Res.string.att_destination, destination
                    ?: stringResource(Res.string.att_new)))
                if (text.isNotBlank()) Text(text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (fileCount > 0) Text(stringResource(Res.string.att_files_count, fileCount))
                Text(stringResource(Res.string.att_manual))
                if (full) Text(stringResource(Res.string.att_limits), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            A13nTextButton(enabled = !full, onClick = confirm) { Text(stringResource(Res.string.att_add_draft)) }
        },
        dismissButton = {
            A13nTextButton(onClick = dismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}
