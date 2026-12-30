package com.saurlax.a13ngo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

@Composable
internal expect fun ChatTimeline(state: WorkbenchState, modifier: Modifier)

@Composable
internal expect fun DecisionBar(state: WorkbenchState)

@Composable
fun ChatTextMessage(
    text: String, user: Boolean, failed: Boolean = false,
    truncated: Boolean = false, truncatedLabel: String = "Content truncated",
    sources: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart) {
        val bubble = if (user) Modifier.widthIn(max = maxWidth * .85f)
            .background(colors.primaryContainer, RoundedCornerShape(18.dp))
            .padding(horizontal = 15.dp, vertical = 9.dp) else Modifier.fillMaxWidth()
        Column(bubble, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (user || failed) SelectionContainer {
                Text(text, style = MaterialTheme.typography.bodyLarge,
                    color = if (failed) colors.error else colors.onPrimaryContainer)
            } else ChatRichText(text)
            if (truncated) Text(truncatedLabel, style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            if (!user && !failed) CopyText(text)
            sources()
        }
    }
}

@Composable
fun ChatExpandable(
    icon: ChatStepIcon,
    title: String,
    subtitle: String?,
    status: String? = null,
    failed: Boolean = false,
    expandLabel: String = "Expand details",
    collapseLabel: String = "Collapse details",
    hasDetails: Boolean = true,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().rowAction(enabled = hasDetails,
                onClickLabel = if (expanded) collapseLabel else expandLabel,
                onClick = { expanded = !expanded }).heightIn(min = 42.dp).padding(horizontal = 10.dp, vertical = 6.dp),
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
            if (hasDetails) Text("›", Modifier.rotate(if (expanded) 90f else 0f), color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.titleMedium)
        }
        if (hasDetails && expanded) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp), content = { content() })
    }
}

@Composable
fun ChatSourceLink(url: String, title: String, onOpen: (String) -> Unit = LocalUriHandler.current::openUri) {
    TextButton(onClick = { onOpen(url) }) {
        Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Suppress("DEPRECATION")
@Composable
internal fun CopyText(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) { delay(1600); copied = false }
    }
    ActionIcon(if (copied) ChatControl.Check else ChatControl.Copy, if (copied) stringResource(Res.string.copied_action) else stringResource(Res.string.copy_action)) {
        clipboard.setText(AnnotatedString(text))
        copied = true
    }
}

internal val ComposerControlSize = 28.dp

@Composable
private fun ComposerIcon(icon: ChatControl, label: String, enabled: Boolean, click: () -> Unit) {
    IconButton(click, Modifier.size(if (LocalDesktopUi.current) ComposerControlSize else 34.dp)
        .semantics { contentDescription = label }, enabled = enabled) {
        ControlIcon(icon)
    }
}

@Composable
internal fun ChatComposer(
    state: WorkbenchState,
    modifier: Modifier,
    keyboardSend: Boolean,
    short: Boolean,
) {
    val draft = state.draft
    val enabled = state.canSend
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    var focused by remember { mutableStateOf(false) }
    val canSend = enabled && draft.hasContent && draft.attachments?.ready != false && !state.catalog.needsSetup
    val placeholder = stringResource(Res.string.composer_hint)
    Column(modifier.background(colors.surface, shape)
        .border(1.dp, if (focused) colors.onSurface.copy(alpha = .32f) else colors.outlineVariant, shape)
        .padding(horizontal = 6.dp, vertical = if (keyboardSend) 4.dp else 8.dp)) {
        draft.attachments?.Previews()
        if (draft.files.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
            draft.files.forEach { file ->
                AttachmentChip(file.name, "${(file.size + 1023) / 1024} KiB", file in draft.uploaded, !state.writing,
                    remove = {
                        draft.files.remove(file)
                        draft.uploaded.remove(file)
                    })
            }
        }
        key(draft) {
            BasicTextField(
                draft.text, { draft.text = it },
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (keyboardSend) 4.dp else 8.dp)
                    .semantics { contentDescription = placeholder }
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent {
                        if (keyboardSend && state.enterToSend && it.type == KeyEventType.KeyDown && it.key == Key.Enter && !it.isShiftPressed) {
                            if (canSend) state.send()
                            true
                        } else false
                    },
                readOnly = state.writing,
                maxLines = if (short) 2 else 5,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                decorationBox = { field ->
                    Box {
                        if (draft.text.isEmpty()) Text(placeholder, color = colors.onSurfaceVariant)
                        field()
                    }
                },
            )
        }
        val desktop = LocalDesktopUi.current
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (desktop) 4.dp else 0.dp)) {
            if (draft.attachments == null) ComposerIcon(ChatControl.Plus, stringResource(Res.string.add_attachment), enabled && draft.files.size < 8, state::attach)
            else draft.attachments.Picker(enabled)
            if (state.selected == null) {
                ComposerIcon(ChatControl.Settings, stringResource(Res.string.workspace_new_configured), !state.writing) {
                    state.panel = if (state.catalog.needsSetup) Panel.Setup else Panel.NewChat
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                ComposerSettings(state)
            }
            if (state.writing || state.readingFile) Note(if (state.readingFile) stringResource(Res.string.reading_file) else stringResource(Res.string.working_status))
            val stop = state.running
            val actionLabel = stringResource(if (stop) Res.string.chat_stop else Res.string.chat_send)
            val actionable = if (stop) state.stopReceipt != null && !state.cancelling else canSend
            IconButton({ if (stop) state.stop() else state.send() }, Modifier.size(if (desktop) ComposerControlSize else if (keyboardSend) 36.dp else 46.dp)
                .semantics { contentDescription = actionLabel }, enabled = actionable) {
                Box(Modifier.size(if (desktop) ComposerControlSize else 32.dp).background(if (actionable) colors.primary else colors.onSurface.copy(alpha = .12f),
                    CircleShape), contentAlignment = Alignment.Center) {
                    ControlIcon(if (stop) ChatControl.Stop else ChatControl.Send,
                        if (actionable) colors.onPrimary else colors.onSurfaceVariant)
                }
            }
        }
    }
}
