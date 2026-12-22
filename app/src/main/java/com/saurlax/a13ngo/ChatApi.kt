package com.saurlax.a13ngo

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import javax.net.ssl.SSLHandshakeException

internal data class ChatThread(val id: String, val title: String?) {
    fun webPath(): String = "/threads/${Uri.encode(id)}"
}

internal data class ChatThreadPage(val threads: List<ChatThread>, val older: String?)

internal data class WorkspacePage<T>(val items: List<T>, val next: String?)

internal enum class ChatRole { User, Assistant, Failure }

internal data class ChatMessage(val key: String, val role: ChatRole, val text: String)

internal data class ChatTranscript(val messages: List<ChatMessage>, val older: String?)

internal data class ChatSetup(val needed: Boolean)

internal data class ChatDetails(
    val thread: ChatThread,
    val model: String?,
    val active: Boolean,
    val receipt: String?,
    val awaitingInput: Boolean,
    val canRun: Boolean,
)

internal data class ChatOperation(val status: String, val failure: String?) {
    val active get() = status == "preparing" || status == "running"
}

internal class ChatRequestException(val status: Int? = null) : IOException()

internal class ChatApi(address: Uri) {
    private val origin = address.buildUpon().encodedPath("").clearQuery().fragment(null).build().toString()
    private val local = address.scheme == "http"
    private val key = address.buildUpon().encodedQuery(address.encodedFragment).fragment(null).build()
        .getQueryParameter("api_key")

    suspend fun setup(): ChatSetup {
        val data = request("/api/setup")
        return ChatSetup(data.getBoolean("needed"))
    }

    suspend fun threads(cursor: String?, search: String? = null): ChatThreadPage {
        val query = search?.let { "&query=${Uri.encode(it)}" }.orEmpty()
        val page = request("/api/threads?limit=30" + cursor.query() + query)
        return ChatThreadPage(
            page.getJSONArray("threads").objects().filter { it.optString("role") == "ordinary" }
                .map { it.thread() },
            page.optionalString("next_cursor"),
        )
    }

    suspend fun create(): ChatThread = request("/api/threads", JSONObject()).thread()

    suspend fun details(id: String): ChatDetails {
        val data = request(threadPath(id))
        val thread = data.getJSONObject("thread")
        val activity = thread.getJSONObject("root_activity")
        val model = data.optJSONObject("model_display")
        val actions = data.getJSONArray("available_actions")
        val allowed = List(actions.length()) { actions.getString(it) }
        return ChatDetails(
            thread.thread(),
            model?.optionalString("model_name") ?: model?.optionalString("agent_name"),
            activity.getString("state") in setOf("running", "preparing"),
            activity.optionalString("receipt_id")?.takeIf { "cancel" in allowed },
            (data.optJSONArray("deferred_requests")?.length() ?: 0) > 0,
            "run" in allowed,
        )
    }

    suspend fun transcript(id: String, cursor: String? = null): ChatTranscript {
        val page = request("${threadPath(id)}/transcript?limit=50" + cursor.query())
        val entries = page.getJSONArray("entries").objects() + page.optJSONArray("boundary_entries").objects()
        val messages = entries.distinctBy { it.getInt("position") }.sortedBy { it.getInt("position") }
            .flatMap { entry ->
                val position = entry.getInt("position")
                val parts = entry.getJSONArray("parts").objects().mapIndexedNotNull { index, item ->
                    if (item.optJSONObject("metadata")?.optBoolean("display", true) == false) return@mapIndexedNotNull null
                    val role = when (item.getString("kind")) {
                        "user" -> ChatRole.User
                        "assistant" -> ChatRole.Assistant
                        else -> return@mapIndexedNotNull null
                    }
                    item.optionalString("text")?.let { ChatMessage("$position:$index", role, it) }
                }
                parts + entry.optJSONArray("failures").objects().map { failure ->
                    ChatMessage("failure:${failure.getString("id")}", ChatRole.Failure, failure.getString("message"))
                }
            }
        return ChatTranscript(messages.distinctBy { it.key }, page.optionalString("next_cursor"))
    }

    suspend fun submit(id: String, text: String): String =
        request("${threadPath(id)}/submit", JSONObject().put("parts", JSONArray().put(text)))
            .getString("receipt_id")

    suspend fun operation(receipt: String): ChatOperation {
        val data = request(operationPath(receipt))
        return ChatOperation(data.getString("status"), data.optJSONObject("failure")?.optionalString("message"))
    }

    suspend fun cancel(receipt: String) {
        if (!request("${operationPath(receipt)}/cancel", JSONObject()).getBoolean("accepted")) {
            throw ChatRequestException()
        }
    }

    private fun threadPath(id: String) = "/api/threads/${Uri.encode(id)}"

    private fun operationPath(receipt: String) = "/api/operations/${Uri.encode(receipt)}"

    private suspend fun request(
        path: String,
        body: JSONObject? = null,
        method: String = if (body == null) "GET" else "POST",
    ): JSONObject = JSONObject(response(path, body, method))

    private suspend fun response(path: String, body: JSONObject?, method: String): String = withContext(Dispatchers.IO) {
        connection(path, method, "application/json", write = { connection ->
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }) { connection -> connection.inputStream.bufferedReader().use { it.readText() } }
    }

    private fun <T> connection(
        path: String,
        method: String,
        accept: String,
        write: (HttpURLConnection) -> Unit = {},
        read: (HttpURLConnection) -> T,
    ): T {
        val url = URL(origin + path)
        val connection = (if (local) url.openConnection(Proxy.NO_PROXY) else url.openConnection()) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.connectTimeout = 5000
            connection.readTimeout = 15000
            connection.setRequestProperty("Accept", accept)
            if (key != null) connection.setRequestProperty("Authorization", "Bearer $key")
            write(connection)
            val status = connection.responseCode
            if (status !in 200..299) throw ChatRequestException(status)
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.thread() = ChatThread(
        getString("thread_id"),
        optionalString("title") ?: optJSONObject("excerpt")?.optionalString("first_input"),
    )

    private fun String?.query() = this?.let { "&cursor=${Uri.encode(it)}" }.orEmpty()

    private fun JSONObject.optionalString(name: String): String? =
        if (isNull(name)) null else getString(name).takeIf { it.isNotBlank() }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { getJSONObject(it) }
}

internal data class ChatIssue(val label: Int, val status: Int? = null)

internal suspend fun chatRequest(onError: (ChatIssue) -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (error: ChatRequestException) {
        val status = error.status
        if (status == 401 || status == 403) onError(ChatIssue(R.string.chat_access_denied))
        else onError(ChatIssue(R.string.chat_request_failed, status))
    } catch (_: SSLHandshakeException) {
        onError(ChatIssue(R.string.workspace_tls))
    } catch (_: IOException) {
        onError(ChatIssue(R.string.workspace_unavailable))
    } catch (_: JSONException) {
        onError(ChatIssue(R.string.chat_response_invalid))
    }
}
