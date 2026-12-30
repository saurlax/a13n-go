package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.*
import com.saurlax.a13ngo.ui.resources.*
import java.net.Proxy
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal val remoteChatSocket = OkHttpClient.Builder().followRedirects(false).build()
internal val localChatSocket = remoteChatSocket.newBuilder().proxy(Proxy.NO_PROXY).build()

internal fun chatLiveMessages(request: Request, local: Boolean, auth: String, threadId: String) =
    callbackFlow<List<ChatMessage>> {
        val projection = LiveChatProjection(threadId)
        val client = if (local) localChatSocket else remoteChatSocket
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(auth)
                webSocket.send(JSONObject().put("version", 1).put("kind", "subscribe").put("channel", "chat")
                    .put("stream", "focus").put("root_thread_id", threadId).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val message = JSONObject(text)
                    if (message.optInt("version") != 1) {
                        close()
                        return
                    }
                    if (message.optString("kind") == "ping") {
                        webSocket.send("""{"version":1,"kind":"pong"}""")
                        return
                    }
                    val frame = message.optJSONObject("frame") ?: return
                    when (frame.optString("kind")) {
                        "reset" -> close()
                        "snapshot", "root_stream", "ready", "event" -> {
                            if (projection.accept(frame)) trySend(projection.messages())
                        }
                    }
                } catch (_: JSONException) {
                    // The transcript remains available through the normal conversation read.
                    close()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close() }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { close() }
        })
        awaitClose { socket.cancel() }
    }.buffer(Channel.CONFLATED)

private class LiveChatProjection(private val threadId: String) {
    private val parts = linkedMapOf<String, JSONObject>()
    private val items = linkedMapOf<String, JSONObject>()
    private var sequence = -1L
    private var replaying = false

    fun accept(frame: JSONObject): Boolean = when (frame.getString("kind")) {
        "snapshot" -> {
            parts.clear()
            items.clear()
            sequence = frame.getJSONObject("snapshot").getLong("cutover_sequence")
            replaying = frame.isNull("resume_cursor")
            !replaying
        }
        "root_stream" -> {
            val history = frame.getJSONArray("events")
            for (i in 0 until history.length()) fold(history.getJSONObject(i))
            false
        }
        "ready" -> {
            replaying = false
            true
        }
        "event" -> {
            val event = frame.getJSONObject("event")
            val next = event.getLong("sequence")
            if (replaying || next <= sequence || event.optString("thread_id") != threadId) false
            else {
                sequence = next
                val patch = event.optJSONObject("item")
                if (patch != null) {
                    applyPatch(patch.getJSONArray("changes"))
                    true
                } else fold(event)
            }
        }
        else -> false
    }

    fun messages(): List<ChatMessage> {
        if (items.isEmpty()) return parts.mapNotNull { (key, part) -> transcriptMessage("live:$key", threadId, part) }
        return items.values.sortedBy { it.getInt("ordinal") }.flatMap { item ->
            val id = item.getString("id")
            val content = item.getJSONObject("content")
            val metadata = content.optJSONObject("metadata")
            when (item.getString("kind")) {
                "reasoning_message", "text_message" -> {
                    if (content.optString("role") == "user" || content.has("input_media")) return@flatMap emptyList()
                    val kind = if (item.getString("kind") == "reasoning_message") "thinking" else "assistant"
                    val part = JSONObject().put("kind", kind).put("text", content.opt("text")).put("metadata", metadata)
                        .put("citations", content.optJSONArray("citations"))
                    listOfNotNull(transcriptMessage("live:$id", threadId, part))
                }
                "tool_call" -> {
                    val callId = content.optString("toolCallId").ifBlank { id }
                    fun part(kind: String) = JSONObject().put("kind", kind).put("metadata", metadata)
                        .put("tool_call_id", callId).put("tool_name", content.opt("toolCallName"))
                    val call = part("tool_call").put("value", content.opt("arguments"))
                    val status = when (item.optString("state")) {
                        "completed" -> "success"
                        "failed" -> "failed"
                        "interrupted" -> "interrupted"
                        else -> null
                    }
                    val result = part(if (content.optBoolean("retry")) "retry" else "tool_result")
                        .put("value", content.opt("value") ?: content.opt("result") ?: content.opt("failure"))
                        .put("content_parts", content.optJSONArray("result_parts"))
                        .put("tool_images", content.optJSONArray("tool_images"))
                        .put("tool_image_unavailable", content.optBoolean("tool_image_unavailable"))
                        .put("outcome", content.optString("outcome").ifBlank { status })
                    listOfNotNull(
                        transcriptMessage("live:$id:call", threadId, call),
                        transcriptMessage("live:$id:result", threadId, result),
                    )
                }
                else -> emptyList()
            }
        }
    }

    private fun applyPatch(changes: JSONArray) {
        for (i in 0 until changes.length()) {
            val change = changes.getJSONObject(i)
            when (change.getString("op")) {
                "create" -> change.getJSONObject("item").let { items[it.getString("id")] = it }
                "update" -> {
                    val item = items[change.getString("id")] ?: continue
                    val content = item.getJSONObject("content")
                    val fields = change.optJSONObject("fields")
                    fields?.keys()?.forEach { item.put(it, fields.opt(it)) }
                    val values = change.optJSONObject("set")
                    values?.keys()?.forEach { content.put(it, values.opt(it)) }
                    val unset = change.optJSONArray("unset") ?: JSONArray()
                    for (j in 0 until unset.length()) content.remove(unset.getString(j))
                    val append = change.optJSONArray("append") ?: JSONArray()
                    for (j in 0 until append.length()) {
                        val delta = append.getJSONObject(j)
                        val path = delta.getJSONArray("path")
                        var target = content
                        for (k in 0 until path.length() - 1) {
                            val key = path.getString(k)
                            target = target.optJSONObject(key) ?: JSONObject().also { target.put(key, it) }
                        }
                        val key = path.getString(path.length() - 1)
                        target.put(key, target.optString(key) + delta.getString("text"))
                    }
                }
            }
        }
    }

    private fun fold(event: JSONObject): Boolean {
        val payload = event.optJSONObject("payload") ?: return false
        val eventType = event.getString("event_type")
        if (payload.optJSONObject("metadata")?.optBoolean("display", true) == false) return false
        return when (eventType) {
            "TOOL_CALL_START", "TOOL_CALL_ARGS", "TOOL_CALL_RESULT" -> {
                val id = payload.getString("toolCallId")
                val callKey = "$id:call"
                val call = parts.getOrPut(callKey) { JSONObject().put("kind", "tool_call").put("tool_call_id", id) }
                when (eventType) {
                    "TOOL_CALL_START" -> call.put("tool_name", payload.optString("toolCallName"))
                    "TOOL_CALL_ARGS" -> call.put("value", call.optString("value") + payload.optString("delta"))
                    "TOOL_CALL_RESULT" -> {
                        val result = parts.getOrPut("$id:result") { JSONObject().put("kind", "tool_result").put("tool_call_id", id) }
                        val value = payload.opt("content")
                        if (value is JSONArray) result.put("content_parts", value) else result.put("value", value)
                        result.put("outcome", payload.optJSONObject("metadata")?.optString("outcome") ?: "success")
                    }
                }
                true
            }
            "TEXT_MESSAGE_START", "REASONING_MESSAGE_START", "TEXT_MESSAGE_CONTENT", "REASONING_MESSAGE_CONTENT" -> {
                val id = payload.getString("messageId")
                if (payload.optString("role") == "user") return false
                val part = parts.getOrPut("$id:text") {
                    JSONObject().put("kind", if (eventType.startsWith("REASONING")) "thinking" else "assistant")
                }
                part.put("text", part.optString("text") + payload.optString("delta"))
                true
            }
            "CUSTOM" -> {
                if (payload.optString("name") == "a13n.display.snapshot") {
                    val snapshot = payload.getJSONObject("value").getJSONArray("items")
                    for (i in 0 until snapshot.length()) {
                        val item = snapshot.getJSONObject(i)
                        items[item.getString("id")] = item
                    }
                    return true
                }
                if (payload.optString("name") != "a13n.harness-ui.tool_images") return false
                val imageEvent = payload.optJSONObject("value")?.optJSONObject("event") ?: return false
                val id = imageEvent.getString("tool_call_id")
                val result = parts.getOrPut("$id:result") { JSONObject().put("kind", "tool_result").put("tool_call_id", id) }
                result.put("tool_images", imageEvent.optJSONArray("images"))
                result.put("tool_image_unavailable", imageEvent.optBoolean("unavailable"))
                true
            }
            else -> false
        }
    }
}
