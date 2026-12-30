package com.saurlax.a13ngo.ui.workspace

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.saurlax.a13ngo.hui.HuiClient
import com.saurlax.a13ngo.hui.HuiRequestException
import com.saurlax.a13ngo.ui.*
import com.saurlax.a13ngo.ui.resources.*
import java.io.IOException
import java.net.URLEncoder
import javax.net.ssl.SSLHandshakeException
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal fun encodePath(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

internal fun WorkspaceThread.webPath() = "/threads/${encodePath(id)}"

internal data class ChatTranscript(val messages: List<ChatMessage>, val older: String?, val completionVersion: Long)

internal data class DeletionPreview(
    val version: Int,
    val workersDigest: String?,
    val workers: Int,
    val schedules: Int,
    val active: Int,
)

internal data class WorkspacePage<T>(val items: List<T>, val next: String?)

internal data class ChatSetup(val needed: Boolean, val defaultAgentId: String?)

internal class ChatRequestException(val status: Int? = null) : IOException()

actual class WorkspaceApi internal constructor(private val endpoint: com.saurlax.a13ngo.hui.HuiEndpoint, internal val client: HuiClient) {
    internal fun liveChat(id: String) = chatLiveMessages(
        okhttp3.Request.Builder().url("$origin/api/realtime/connect").header("Origin", origin).build(),
        origin.startsWith("http:"), JSONObject().put("api_key", endpoint.apiKey ?: JSONObject.NULL).toString(), id,
    )

    internal suspend fun attachmentBitmap(attachment: ChatAttachment) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        decodeAttachment(client.attachmentBytes(attachment.threadId, attachment.id))
    }

    internal val origin get() = client.origin
    internal suspend fun setup(rediscover: Boolean = false): ChatSetup {
        val path = if (rediscover) "/api/setup?rediscover=true" else "/api/setup"
        val data = request(path)
        return ChatSetup(data.getBoolean("needed"), data.optionalString("default_agent"))
    }

    /** Raw setup/model responses are intentionally retained: the server owns provider schemas. */
    internal suspend fun modelChoices(): JSONObject = request("/api/models/choices")

    internal suspend fun prepareModel(options: JSONObject): JSONObject = request("/api/models/prepare", options)

    internal suspend fun setupPreview(options: JSONObject): JSONObject = request("/api/setup/preview", options)

    internal suspend fun applySetup(options: JSONObject): JSONObject = request("/api/setup/apply", options)

    internal suspend fun authKeys(): JSONArray = JSONArray(response("/api/auth/keys", null, "GET"))

    internal suspend fun updateAuthKey(reference: String, secret: String): JSONObject = request(
        "/api/auth/keys", JSONObject().put("credential_ref", reference).put("key", secret), method = "PUT",
    )

    internal suspend fun deleteAuthKey(reference: String) {
        response("/api/auth/keys/${encodePath(reference)}", null, "DELETE")
    }

    internal suspend fun mobileModels(): List<MobileModel> =
        JSONArray(response("/api/apps/a13n-go/models", null, "GET")).objects().map {
            MobileModel(it.getString("id"), it.getString("name"))
        }

    internal suspend fun updateHistory(row: HistoryThread, action: HistoryAction, title: String): WorkspaceThread {
        val path = threadPath(row.thread.id)
        val patch = when (action) {
            HistoryAction.Unread -> return request("$path/unread", method = "POST").thread()
            HistoryAction.Fork -> return request("$path/fork", method = "POST").thread()
            HistoryAction.Promote -> return request("$path/coordinator", method = "POST").thread()
            HistoryAction.Followup -> return request(
                "$path/coordinator", JSONObject().put("auto_followup", !row.autoFollowup), "PATCH",
            ).thread()
            HistoryAction.Pin -> JSONObject().put("pinned", !row.pinned)
            HistoryAction.Star -> JSONObject().put("starred", !row.starred)
            HistoryAction.Rename -> JSONObject().put("title", title)
            HistoryAction.Archive -> JSONObject().put("archived", !row.archived)
            else -> error("Not a thread update: $action")
        }
        return request(
            "$path/metadata",
            JSONObject().put("expected_version", row.metadataVersion).put("patch", patch),
            method = "PATCH",
        ).thread()
    }

    internal suspend fun acknowledgeRead(receipt: HistoryReadReceipt) {
        val item = JSONObject().put("thread_id", receipt.id)
            .put("read_state_version", receipt.readVersion)
            .put("completion_version", receipt.completionVersion)
        request("/api/threads/read", JSONObject().put("threads", JSONArray().put(item)))
    }

    internal suspend fun latestHistoryTitle(row: HistoryThread): HistoryThread {
        val latest = request(threadPath(row.thread.id)).getJSONObject("thread")
        return row.copy(thread = latest.thread(), metadataVersion = latest.getInt("metadata_version"))
    }

    internal suspend fun deletionPreview(id: String): DeletionPreview {
        val preview = request("${threadPath(id)}/deletion")
        return DeletionPreview(
            version = preview.getInt("expected_version"),
            workersDigest = if (preview.getString("role") == "coordinator") preview.getString("workers_digest") else null,
            workers = preview.getInt("worker_count"),
            schedules = preview.getInt("schedule_count"),
            active = preview.getInt("active_count"),
        )
    }

    internal suspend fun deleteThread(id: String, preview: DeletionPreview): List<String> {
        val path = buildString {
            append(threadPath(id)).append("?expected_version=").append(preview.version)
            preview.workersDigest?.let { append("&delete_workers=true&workers_digest=").append(encodePath(it)) }
            if (preview.active > 0) append("&stop_active=true")
        }
        val ids = JSONArray(response(path, null, "DELETE"))
        return List(ids.length()) { ids.getString(it) }
    }

    internal suspend fun version(): String = request("/api/status").getString("version")

    internal suspend fun updateInbox(id: String, done: Boolean? = null, read: Boolean? = null) {
        val changes = JSONObject()
        if (done != null) changes.put("done", done)
        if (read != null) changes.put("read", read)
        request("/api/inbox/${encodePath(id)}", changes, method = "PATCH")
    }

    private fun threadPath(id: String) = "/api/threads/${encodePath(id)}"

    internal suspend fun transcript(id: String, cursor: String? = null): ChatTranscript {
        val page = request("${threadPath(id)}/transcript?limit=50" + cursor.query())
        val entries = page.getJSONArray("entries").objects() + page.optJSONArray("boundary_entries").objects()
        val messages = entries.distinctBy { it.getInt("position") }.sortedBy { it.getInt("position") }
            .flatMap { entry ->
                val position = entry.getInt("position")
                val parts = entry.getJSONArray("parts").objects().mapIndexedNotNull { index, part ->
                    transcriptMessage("$position:$index", id, part)
                }
                parts + entry.optJSONArray("failures").objects().map { failure ->
                    ChatMessage("failure:${failure.getString("id")}", ChatRole.Failure, ChatContent.Text(failure.getString("message")))
                }
            }
        return ChatTranscript(
            messages.distinctBy { it.key }, page.optionalString("next_cursor"), page.optLong("completion_version"),
        )
    }

    internal suspend fun request(
        path: String,
        body: JSONObject? = null,
        method: String = if (body == null) "GET" else "POST",
    ): JSONObject = JSONObject(response(path, body, method))

    internal suspend fun response(path: String, body: JSONObject?, method: String, maxBytes: Long? = null): String = try {
        client.workspaceRequest(path, method, body?.toString(), maxBytes)
    } catch (e: HuiRequestException) {
        throw ChatRequestException(e.status)
    }

    private fun String?.query() = this?.let { "&cursor=${encodePath(it)}" }.orEmpty()

}

private fun JSONObject.optionalString(name: String): String? =
    if (isNull(name)) null else getString(name).takeIf { it.isNotBlank() }

internal fun JSONObject.thread() = WorkspaceThread(
    getString("thread_id"),
    optionalString("title") ?: optJSONObject("excerpt")?.optionalString("first_input"),
)

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { getJSONObject(it) }

internal fun JSONArray.strings() = List(length()) { getString(it) }

internal data class ChatIssue(val label: StringResource, val status: Int? = null)

internal suspend fun chatRequest(onError: (ChatIssue) -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (error: HuiRequestException) {
        onError(ChatIssue(Res.string.chat_request_failed, error.status))
    } catch (error: ChatRequestException) {
        val status = error.status
        if (status == 401 || status == 403) onError(ChatIssue(Res.string.chat_access_denied))
        else onError(ChatIssue(Res.string.chat_request_failed, status))
    } catch (_: SSLHandshakeException) {
        onError(ChatIssue(Res.string.workspace_tls))
    } catch (_: IOException) {
        onError(ChatIssue(Res.string.workspace_unavailable))
    } catch (_: JSONException) {
        onError(ChatIssue(Res.string.chat_response_invalid))
    }
}

@Composable
internal fun ChatIssueText(issue: ChatIssue, modifier: Modifier = Modifier) {
    val text = if (issue.status == null) stringResource(issue.label)
    else stringResource(Res.string.chat_http_error, issue.status)
    Text(text, modifier, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
