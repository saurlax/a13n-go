package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.saurlax.a13ngo.ui.*
import com.saurlax.a13ngo.ui.ChatCode
import com.saurlax.a13ngo.ui.ChatExpandable
import com.saurlax.a13ngo.ui.ChatRichText
import com.saurlax.a13ngo.ui.ChatSourceLink
import com.saurlax.a13ngo.ui.ChatStepIcon
import com.saurlax.a13ngo.ui.ChatTextMessage
import com.saurlax.a13ngo.ui.chatStepIcon
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ChatTranscriptRow(message: ChatMessage, api: WorkspaceApi, active: Boolean) {
    val user = message.role == ChatRole.User
    val bubble = RoundedCornerShape(20.dp, 20.dp, 5.dp, 20.dp)
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        when (val content = message.content) {
            is ChatContent.Text -> ChatTextMessage(
                content.text, user, failed = message.role == ChatRole.Failure,
                truncated = content.truncated, truncatedLabel = stringResource(Res.string.chat_content_truncated),
            ) {
                content.sources.forEach { link -> ChatSourceLink(link.url, link.title) }
            }
            is ChatContent.Tool -> ChatToolRow(content, api, active)
            is ChatContent.Thinking -> ChatExpandable(
                hasDetails = content.text.isNotBlank(),
                icon = ChatStepIcon.Thought,
                title = stringResource(Res.string.chat_thought),
                subtitle = null,
                expandLabel = stringResource(Res.string.chat_expand_details),
                collapseLabel = stringResource(Res.string.chat_collapse_details),
                status = content.durationMs?.let { stringResource(Res.string.chat_tool_seconds, "%.1f".format(it / 1000f)) },
            ) { ChatRichText(content.text) }
            is ChatContent.Attachment -> Box(Modifier.fillMaxWidth(0.86f), contentAlignment = Alignment.CenterEnd) {
                if (content.attachment.isImage) ChatImage(api, content.attachment)
                else Text(content.attachment.name, Modifier.background(colors.surfaceVariant, bubble).padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
            is ChatContent.Media -> {
                if (content.link != null) {
                    ChatSourceLink(content.link, content.label ?: stringResource(Res.string.chat_open_media))
                } else {
                    Text(stringResource(Res.string.chat_media_unavailable), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ChatToolRow(tool: ChatContent.Tool, api: WorkspaceApi, active: Boolean) {
    val result = tool.result
    val call = tool.call
    val name = call?.name ?: result?.name
    val title = name?.replace('_', ' ') ?: stringResource(Res.string.chat_tool)
    val status = when (result?.outcome) {
        "success" -> Res.string.chat_tool_done
        "failed" -> Res.string.chat_history_failed
        "denied" -> Res.string.chat_tool_denied
        "interrupted" -> Res.string.chat_tool_interrupted
        "retried" -> Res.string.chat_tool_retried
        "skipped" -> Res.string.chat_tool_skipped
        else -> if (result?.output != null || result?.images?.isNotEmpty() == true) Res.string.chat_tool_done
        else if (active) Res.string.chat_history_running else Res.string.chat_tool_no_result
    }
    val failed = status == Res.string.chat_history_failed || status == Res.string.chat_tool_denied
    val hasDetails = !call?.arguments.isNullOrBlank() || !result?.output.isNullOrBlank() ||
        !result?.images.isNullOrEmpty() || !result?.mediaLinks.isNullOrEmpty() ||
        result?.durationMs != null || result?.omitted == true || result?.imageUnavailable == true
    ChatExpandable(chatStepIcon(name), title, call?.summary, stringResource(status), failed,
        stringResource(Res.string.chat_expand_details), stringResource(Res.string.chat_collapse_details), hasDetails = hasDetails) {
        call?.arguments?.let { SelectionContainer { ChatCode(it, stringResource(Res.string.chat_tool_input)) } }
        result?.output?.let { SelectionContainer { ChatCode(it, stringResource(Res.string.chat_tool_output)) } }
        result?.images?.forEach { ChatImage(api, it) }
        result?.mediaLinks?.forEach { ChatSourceLink(it, stringResource(Res.string.chat_open_media)) }
        if (result?.omitted == true || result?.imageUnavailable == true) {
            Text(stringResource(if (result.imageUnavailable) Res.string.chat_media_unavailable else Res.string.chat_content_truncated),
                style = MaterialTheme.typography.bodySmall)
        }
        if (result?.durationMs != null) {
            Text(stringResource(Res.string.chat_tool_seconds, "%.1f".format(result.durationMs / 1000f)),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChatImage(api: WorkspaceApi, attachment: ChatAttachment) {
    var bitmap by remember(attachment) { mutableStateOf<ImageBitmap?>(null) }
    var issue by remember(attachment) { mutableStateOf<ChatIssue?>(null) }
    var attempt by remember(attachment) { mutableIntStateOf(0) }
    var preview by remember(attachment) { mutableStateOf(false) }
    LaunchedEffect(api, attachment, attempt) {
        issue = null
        chatRequest({ issue = it }) { bitmap = api.attachmentBitmap(attachment) }
    }
    val image = bitmap
    if (image != null) {
        val previewLabel = stringResource(Res.string.chat_image_preview)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Image(
                image, attachment.name,
                Modifier.heightIn(max = 240.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = previewLabel) { preview = true },
                contentScale = ContentScale.Fit,
            )
        }
        if (preview) Dialog(onDismissRequest = { preview = false }) {
            Surface(shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(image, attachment.name, Modifier.fillMaxWidth().heightIn(max = 540.dp), contentScale = ContentScale.Fit)
                    A13nTextButton(onClick = { preview = false }) { Text(stringResource(Res.string.inbox_close)) }
                }
            }
        }
    } else if (issue != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(Res.string.chat_media_unavailable), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            A13nTextButton(onClick = { attempt++ }) { Text(stringResource(Res.string.retry)) }
        }
    } else {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(attachment.name, style = MaterialTheme.typography.bodySmall)
        }
    }
}
