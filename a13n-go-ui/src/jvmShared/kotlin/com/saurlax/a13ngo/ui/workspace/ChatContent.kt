package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.*
import com.saurlax.a13ngo.ui.resources.*
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun transcriptMessage(key: String, threadId: String, part: JSONObject): ChatMessage? {
    val metadata = part.optJSONObject("metadata")
    if (metadata?.optBoolean("display", true) == false) return null
    val kind = part.getString("kind")
    val role = when (kind) {
        "user", "media" -> ChatRole.User
        else -> ChatRole.Assistant
    }
    val text = part.text("text")
    val duration = if (part.isNull("duration_ms")) null else part.optLong("duration_ms")
    val attachment = metadata?.optJSONObject("harness_ui")?.optJSONObject("attachment")?.chatAttachment(threadId)
    val content = when (kind) {
        "user", "media" -> if (attachment != null) {
            ChatContent.Attachment(attachment)
        } else if (kind == "media") {
            val json = part.optJSONObject("value") ?: parseObject(text)
            ChatContent.Media(json?.text("media_type"), chatWebUrl(json?.text("url")))
        } else {
            ChatContent.Text(text ?: return null, part.optBoolean("text_truncated"))
        }
        "assistant" -> ChatContent.Text(text ?: return null, part.optBoolean("text_truncated"), part.citationLinks())
        "thinking" -> ChatContent.Thinking(text ?: return null, duration)
        "tool_call" -> {
            val arguments = part.opt("value")
            val fields = arguments as? JSONObject ?: parseObject(arguments as? String)
            val summary = fields?.text("command") ?: fields?.text("CommandLine") ?: fields?.text("file_path")
                ?: fields?.text("path") ?: fields?.text("query") ?: fields?.text("url")
            ChatContent.Tool(ChatToolCall(part.text("tool_call_id"), part.text("tool_name"), formatValue(arguments), summary), null)
        }
        "tool_result", "retry" -> {
            val value = part.opt("value")
            val fields = value as? JSONObject ?: parseObject(value as? String)
            val parts = part.optJSONArray("content_parts").objects()
            val output = text ?: parts.mapNotNull { it.text("text") }.joinToString("\n").takeIf { it.isNotEmpty() }
                ?: formatValue(value)
            val images = part.optJSONArray("tool_images").objects().mapNotNull { item ->
                val owner = item.text("thread_id") ?: return@mapNotNull null
                item.optJSONObject("attachment")?.chatAttachment(owner)?.takeIf { it.isImage }
            }.distinct()
            val links = parts.filter { it.text("type") == "image" }.mapNotNull { item ->
                chatWebUrl(item.optJSONObject("source")?.text("value"))
            }.distinct()
            val exit = fields?.optJSONObject("status")?.opt("exit_code") ?: fields?.opt("exit_code")
            val outcome = when {
                kind == "retry" -> "retried"
                (exit is Number && exit.toInt() != 0) || fields?.opt("ok") == false -> "failed"
                else -> part.text("outcome")
            }
            ChatContent.Tool(null, ChatToolResult(
                part.text("tool_call_id"), part.text("tool_name"), outcome, output, images, links,
                part.optBoolean("tool_image_unavailable"), part.optBoolean("value_omitted"), duration,
            ))
        }
        else -> return null
    }
    return ChatMessage(key, role, content)
}

internal fun pairToolResults(messages: List<ChatMessage>): List<ChatMessage> {
    val rows = mutableListOf<ChatMessage>()
    val waiting = mutableMapOf<String, Int>()
    for (message in messages) {
        val tool = message.content as? ChatContent.Tool
        val result = tool?.result
        val previous = result?.id?.let { waiting.remove(it) }
        if (previous != null) {
            val call = (rows[previous].content as ChatContent.Tool).call
            rows[previous] = rows[previous].copy(content = ChatContent.Tool(call, result))
        } else {
            tool?.call?.id?.let { waiting[it] = rows.size }
            rows.add(message)
        }
    }
    return rows
}

internal fun JSONObject.chatAttachment(threadId: String): ChatAttachment? {
    val id = text("attachment_id") ?: return null
    val name = text("name") ?: return null
    val mediaType = text("media_type") ?: return null
    return ChatAttachment(threadId, id, name, mediaType)
}

internal fun chatWebUrl(value: String?): String? {
    if (value == null) return null
    return value.takeIf { com.saurlax.a13ngo.ui.isChatWebUrl(it) }
}

private fun JSONObject.citationLinks() = optJSONArray("citations").objects().flatMap { citation ->
    citation.optJSONArray("sources").objects().mapNotNull { source ->
        val url = chatWebUrl(source.text("url")) ?: return@mapNotNull null
        ChatLink(source.text("title") ?: java.net.URI(url).host.orEmpty(), url)
    }
}.distinctBy { it.url }

private fun parseObject(text: String?): JSONObject? =
    if (text?.trimStart()?.startsWith("{") != true) null
    else try {
        JSONObject(text)
    } catch (_: JSONException) {
        null
    }

private fun formatValue(value: Any?): String? = when (value) {
    null, JSONObject.NULL -> null
    is JSONObject -> value.toString(2)
    is JSONArray -> value.toString(2)
    else -> value.toString().takeIf { it.isNotBlank() }
}

private fun JSONObject.text(key: String) = (opt(key) as? String)?.takeIf { it.isNotBlank() }
