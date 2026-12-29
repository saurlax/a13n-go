package com.saurlax.a13ngo

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private sealed interface ChatMarkup {
    data class Paragraph(val text: String, val heading: Boolean = false) : ChatMarkup
    data class Code(val text: String, val language: String?) : ChatMarkup
    data class Table(val rows: List<List<String>>) : ChatMarkup
}

private val headingPrefix = Regex("^#{1,6}\\s+")
private val listPrefix = Regex("^([-+*])\\s+")
private val tableDivider = Regex("^\\s*\\|?\\s*:?-{3,}:?\\s*(?:\\|\\s*:?-{3,}:?\\s*)+\\|?\\s*$")
private val inlineMarkup = Regex("`([^`\\n]+)`|\\*\\*([^*\\n]+)\\*\\*|\\*([^*\\n]+)\\*|!?\\[([^\\]\\n]*)]\\((https?://[^\\s)]+)\\)")

private fun markdownBlocks(text: String): List<ChatMarkup> = buildList {
    val lines = text.lines()
    val paragraph = mutableListOf<String>()
    fun flush() {
        if (paragraph.isNotEmpty()) add(ChatMarkup.Paragraph(paragraph.joinToString("\n")))
        paragraph.clear()
    }
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        when {
            line.trimStart().startsWith("```") -> {
                flush()
                val language = line.trim().removePrefix("```").takeIf { it.isNotBlank() }
                val start = ++index
                while (index < lines.size && !lines[index].trimStart().startsWith("```")) index++
                add(ChatMarkup.Code(lines.subList(start, index).joinToString("\n"), language))
                index++
            }
            '|' in line && lines.getOrNull(index + 1)?.let(tableDivider::matches) == true -> {
                flush()
                val rows = mutableListOf(tableCells(line))
                index += 2
                while (index < lines.size && '|' in lines[index] && lines[index].isNotBlank()) {
                    rows.add(tableCells(lines[index++]))
                }
                add(ChatMarkup.Table(rows))
            }
            headingPrefix.containsMatchIn(line) -> {
                flush()
                add(ChatMarkup.Paragraph(line.replaceFirst(headingPrefix, ""), heading = true))
                index++
            }
            line.isBlank() -> {
                flush()
                index++
            }
            else -> {
                paragraph.add(line.replaceFirst(listPrefix, "• "))
                index++
            }
        }
    }
    flush()
}

private fun tableCells(line: String) = line.trim().removePrefix("|").removeSuffix("|").split('|').map(String::trim)

@Composable
internal fun ChatMarkdown(text: String) {
    val blocks = remember(text) { markdownBlocks(text) }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is ChatMarkup.Paragraph -> ChatInlineText(block.text, block.heading)
                    is ChatMarkup.Code -> ChatCode(block.text, block.language)
                    is ChatMarkup.Table -> Column(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        block.rows.forEachIndexed { index, row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                row.forEach { cell ->
                                    Box(
                                        Modifier.width(132.dp).background(MaterialTheme.colorScheme.surfaceVariant)
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                    ) { ChatInlineText(cell, bold = index == 0) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatInlineText(text: String, bold: Boolean) {
    val colors = MaterialTheme.colorScheme
    val annotated = remember(text, colors.surfaceVariant, colors.primary) {
        buildAnnotatedString {
            var end = 0
            for (match in inlineMarkup.findAll(text)) {
                append(text.substring(end, match.range.first))
                val groups = match.groups
                val url = chatWebUrl(groups[5]?.value)
                when {
                    groups[1] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceVariant)) {
                        append(requireNotNull(groups[1]).value)
                    }
                    groups[2] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(requireNotNull(groups[2]).value) }
                    groups[3] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(requireNotNull(groups[3]).value) }
                    url != null -> withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(
                        color = colors.primary, textDecoration = TextDecoration.Underline,
                    )))) { append(groups[4]?.value?.ifBlank { url } ?: url) }
                    else -> append(match.value)
                }
                end = match.range.last + 1
            }
            append(text.substring(end))
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyLarge, fontWeight = if (bold) FontWeight.SemiBold else null)
}

@Composable
internal fun ChatCode(text: String, label: String? = null) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                label ?: "code",
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.material3.TextButton(
                onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                    copied = true
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            ) {
                Text(if (copied) "✓" else "📋", style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(text, Modifier.horizontalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace)
    }
}
