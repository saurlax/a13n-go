package com.saurlax.a13ngo

import android.graphics.Bitmap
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@Composable
internal fun ChatTranscriptRow(message: ChatMessage, api: ChatApi, active: Boolean) {
    val user = message.role == ChatRole.User
    val bubble = RoundedCornerShape(20.dp, 20.dp, 5.dp, 20.dp)
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        when (val content = message.content) {
            is ChatContent.Text -> {
                Box(if (user) Modifier.fillMaxWidth(0.86f) else Modifier, contentAlignment = Alignment.CenterEnd) {
                    val style = if (user) {
                        Modifier.background(colors.primaryContainer, bubble).padding(horizontal = 15.dp, vertical = 8.dp)
                    } else Modifier
                    Column(style, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (user || message.role == ChatRole.Failure) {
                            SelectionContainer {
                                Text(content.text, style = MaterialTheme.typography.bodyLarge,
                                    color = if (user) colors.onPrimaryContainer else colors.error)
                            }
                        } else ChatMarkdown(content.text)
                        if (content.truncated) {
                            Text(stringResource(R.string.chat_content_truncated), style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant)
                        }
                        content.sources.forEach { link -> ChatSourceLink(link.url, link.title) }
                    }
                }
            }
            is ChatContent.Tool -> ChatToolRow(content, api, active)
            is ChatContent.Thinking -> ChatExpandable(
                icon = ChatStepIcon.Thought,
                title = stringResource(R.string.chat_thought),
                subtitle = null,
                status = content.durationMs?.let { stringResource(R.string.chat_tool_seconds, it / 1000f) },
            ) { ChatMarkdown(content.text) }
            is ChatContent.Attachment -> Box(Modifier.fillMaxWidth(0.86f), contentAlignment = Alignment.CenterEnd) {
                if (content.attachment.isImage) ChatImage(api, content.attachment)
                else Text(content.attachment.name, Modifier.background(colors.surfaceVariant, bubble).padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
            is ChatContent.Media -> {
                if (content.link != null) {
                    ChatSourceLink(content.link, content.label ?: stringResource(R.string.chat_open_media))
                } else {
                    Text(stringResource(R.string.chat_media_unavailable), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ChatToolRow(tool: ChatContent.Tool, api: ChatApi, active: Boolean) {
    val result = tool.result
    val call = tool.call
    val name = call?.name ?: result?.name
    val title = name?.replace('_', ' ') ?: stringResource(R.string.chat_tool)
    val status = when (result?.outcome) {
        "success" -> R.string.chat_tool_done
        "failed" -> R.string.chat_history_failed
        "denied" -> R.string.chat_tool_denied
        "interrupted" -> R.string.chat_tool_interrupted
        "retried" -> R.string.chat_tool_retried
        "skipped" -> R.string.chat_tool_skipped
        else -> if (result?.output != null || result?.images?.isNotEmpty() == true) R.string.chat_tool_done
        else if (active) R.string.chat_history_running else R.string.chat_tool_no_result
    }
    val failed = status == R.string.chat_history_failed || status == R.string.chat_tool_denied
    ChatExpandable(chatStepIcon(name), title, call?.summary, stringResource(status), failed) {
        call?.arguments?.let { SelectionContainer { ChatCode(it, stringResource(R.string.chat_tool_input)) } }
        result?.output?.let { SelectionContainer { ChatCode(it, stringResource(R.string.chat_tool_output)) } }
        result?.images?.forEach { ChatImage(api, it) }
        result?.mediaLinks?.forEach { ChatSourceLink(it, stringResource(R.string.chat_open_media)) }
        if (result?.omitted == true || result?.imageUnavailable == true) {
            Text(stringResource(if (result.imageUnavailable) R.string.chat_media_unavailable else R.string.chat_content_truncated),
                style = MaterialTheme.typography.bodySmall)
        }
        if (result?.durationMs != null) {
            Text(stringResource(R.string.chat_tool_seconds, result.durationMs / 1000f),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (call?.arguments == null && result?.output == null && result?.images.isNullOrEmpty() &&
            result?.mediaLinks.isNullOrEmpty() && result?.durationMs == null && result?.omitted != true &&
            result?.imageUnavailable != true
        ) Text(stringResource(R.string.chat_tool_no_details), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ChatExpandable(
    icon: ChatStepIcon,
    title: String,
    subtitle: String?,
    status: String?,
    failed: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(shape).clickable(role = Role.Button,
                onClickLabel = stringResource(if (expanded) R.string.chat_collapse_details else R.string.chat_expand_details),
                onClick = { expanded = !expanded }).heightIn(min = 42.dp).padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatStepGlyph(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (status != null) Text(status, style = MaterialTheme.typography.labelMedium,
                color = if (failed) colors.error else colors.onSurfaceVariant)
            Text("›", Modifier.rotate(if (expanded) 90f else 0f), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp), content = { content() })
    }
}

@Composable
private fun ChatSourceLink(url: String, title: String) {
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { uriHandler.openUri(url) }) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChatImage(api: ChatApi, attachment: ChatAttachment) {
    var bitmap by remember(attachment) { mutableStateOf<Bitmap?>(null) }
    var issue by remember(attachment) { mutableStateOf<ChatIssue?>(null) }
    var attempt by remember(attachment) { mutableIntStateOf(0) }
    var preview by remember(attachment) { mutableStateOf(false) }
    LaunchedEffect(api, attachment, attempt) {
        issue = null
        chatRequest({ issue = it }) { bitmap = api.attachmentBitmap(attachment) }
    }
    val image = bitmap?.asImageBitmap()
    if (image != null) {
        val previewLabel = stringResource(R.string.chat_image_preview)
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
                    TextButton(onClick = { preview = false }) { Text(stringResource(R.string.inbox_close)) }
                }
            }
        }
    } else if (issue != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.chat_media_unavailable), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.retry)) }
        }
    } else {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(attachment.name, style = MaterialTheme.typography.bodySmall)
        }
    }
}
