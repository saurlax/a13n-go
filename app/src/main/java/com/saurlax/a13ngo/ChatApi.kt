package com.saurlax.a13ngo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import javax.net.ssl.SSLHandshakeException

internal data class ChatThread(val id: String, val title: String?) {
    fun webPath(): String = "/threads/${Uri.encode(id)}"
}

internal data class ChatThreadPage(val threads: List<ChatThread>, val older: String?)

internal enum class HistoryStatus { Preparing, Running, Waiting, Failed, Unknown }

internal data class DeletionPreview(
    val version: Int,
    val workersDigest: String?,
    val workers: Int,
    val schedules: Int,
    val active: Int,
)

internal data class HistoryReadReceipt(val id: String, val readVersion: Long, val completionVersion: Long)

internal data class HistoryLink(val url: String, val label: String, val title: String?)

internal data class HistoryThread(
    val thread: ChatThread,
    val projectId: String?,
    val projectName: String,
    val touchedAt: String,
    val status: HistoryStatus?,
    val metadataVersion: Int,
    val role: String,
    val source: String,
    val child: Boolean,
    val memory: Boolean,
    val scheduled: Boolean,
    val appOwned: Boolean,
    val archived: Boolean,
    val inactive: Boolean,
    val pending: Boolean,
    val autoFollowup: Boolean,
    val pinned: Boolean,
    val starred: Boolean,
    val unread: Boolean,
    val readReceipt: HistoryReadReceipt?,
    val gitBranch: String?,
    val gitDetached: Boolean,
    val links: List<HistoryLink>,
    val remoteHost: Boolean,
    val hostName: String?,
    val additionalHosts: Int,
    val activeWorkers: Int,
)

internal data class MobileModel(val id: String, val name: String)

internal data class InboxEntry(
    val id: String,
    val thread: ChatThread,
    val title: String,
    val message: String,
    val unread: Boolean,
)

internal data class ScheduleEntry(
    val id: String,
    val name: String,
    val prompt: String,
    val nextAt: String?,
    val status: String,
    val version: Int,
) {
    fun webPath(): String = "/schedules/${Uri.encode(id)}"
}

internal data class WorkspacePage<T>(val items: List<T>, val next: String?)

internal data class ChatTranscript(val messages: List<ChatMessage>, val older: String?, val completionVersion: Long)

internal data class ChatSetup(val needed: Boolean, val defaultAgentId: String?)

internal data class ChatModel(val id: String, val name: String, val route: String)

internal data class ChatModelCatalog(
    val models: List<ChatModel>,
    val agentDefaults: Map<String, String>,
    val externalAgents: Set<String>,
)

internal data class ChatModelConfiguration(
    val version: Int,
    val agentId: String?,
    val canChange: Boolean,
    val modelId: String?,
)

internal data class ChatDetails(
    val thread: ChatThread,
    val model: String?,
    val modelConfiguration: ChatModelConfiguration,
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
        return ChatSetup(data.getBoolean("needed"), data.optionalString("default_agent"))
    }

    suspend fun chatModels(): ChatModelCatalog {
        val catalog = request("/api/selectors")
        val agents = catalog.getJSONArray("agents").objects()
        return ChatModelCatalog(
            models = catalog.optJSONArray("models").objects().map { item ->
                ChatModel(item.getString("model_id"), item.getString("name"), item.getString("route"))
            },
            agentDefaults = agents.mapNotNull { item ->
                item.optionalString("model_id")?.let { item.getString("agent_id") to it }
            }.toMap(),
            externalAgents = agents.filter { it.optString("kind") == "acp_agent" }
                .map { it.getString("agent_id") }.toSet(),
        )
    }

    fun mobileSocketRequest(): Request {
        check(local)
        return Request.Builder()
            .url("$origin/api/apps/a13n-go/live")
            .header("Origin", origin)
            .build()
    }

    fun socketAuth(): String = JSONObject().put("api_key", key ?: JSONObject.NULL).toString()

    fun liveChat(threadId: String): Flow<List<ChatMessage>> = chatLiveMessages(
        Request.Builder().url("$origin/api/realtime/connect").header("Origin", origin).build(),
        local, socketAuth(), threadId,
    )

    suspend fun mobileModels(): List<MobileModel> =
        JSONArray(response("/api/apps/a13n-go/models", null, "GET")).objects().map {
            MobileModel(it.getString("id"), it.getString("name"))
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

    suspend fun history(cursor: String?): WorkspacePage<HistoryThread> {
        val pinned = mutableListOf<HistoryThread>()
        if (cursor == null) {
            // Pinning does not change touched_at, so older pins need their own query.
            var next: String? = null
            do {
                val page = request("/api/threads/activity?limit=100&independent_only=true&pinned=true" + next.query())
                pinned += page.getJSONArray("rows").objects().map { it.historyThread() }
                next = page.optionalString("next_cursor")
            } while (next != null)
        }
        val page = request(
            "/api/threads/activity?limit=30&independent_only=true&pinned=false&include_active=true" +
                "&include_pending=true&include_starred=true" + cursor.query(),
        )
        val rows = page.optJSONArray("active_rows").objects() +
            page.optJSONArray("pending_rows").objects() +
            page.optJSONArray("starred_rows").objects() +
            page.getJSONArray("rows").objects()
        return WorkspacePage(
            pinned + rows.map { it.historyThread() },
            page.optionalString("next_cursor"),
        )
    }

    suspend fun updateHistory(row: HistoryThread, action: HistoryAction, title: String): ChatThread {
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

    suspend fun acknowledgeRead(receipt: HistoryReadReceipt) {
        val item = JSONObject().put("thread_id", receipt.id)
            .put("read_state_version", receipt.readVersion)
            .put("completion_version", receipt.completionVersion)
        request("/api/threads/read", JSONObject().put("threads", JSONArray().put(item)))
    }

    suspend fun latestHistoryTitle(row: HistoryThread): HistoryThread {
        val latest = request(threadPath(row.thread.id)).getJSONObject("thread")
        return row.copy(thread = latest.thread(), metadataVersion = latest.getInt("metadata_version"))
    }

    suspend fun deletionPreview(id: String): DeletionPreview {
        val preview = request("${threadPath(id)}/deletion")
        return DeletionPreview(
            version = preview.getInt("expected_version"),
            workersDigest = if (preview.getString("role") == "coordinator") preview.getString("workers_digest") else null,
            workers = preview.getInt("worker_count"),
            schedules = preview.getInt("schedule_count"),
            active = preview.getInt("active_count"),
        )
    }

    suspend fun deleteThread(id: String, preview: DeletionPreview): List<String> {
        val path = buildString {
            append(threadPath(id)).append("?expected_version=").append(preview.version)
            preview.workersDigest?.let { append("&delete_workers=true&workers_digest=").append(Uri.encode(it)) }
            if (preview.active > 0) append("&stop_active=true")
        }
        val ids = JSONArray(response(path, null, "DELETE"))
        return List(ids.length()) { ids.getString(it) }
    }

    suspend fun version(): String = request("/api/status").getString("version")

    suspend fun inbox(done: Boolean, cursor: String?): WorkspacePage<InboxEntry> {
        val state = if (done) "done" else "open"
        val before = cursor?.let { "&before=${Uri.encode(it)}" }.orEmpty()
        val page = request("/api/inbox?state=$state&limit=30$before")
        return WorkspacePage(
            page.getJSONArray("items").objects().map { item ->
                InboxEntry(
                    id = item.getString("item_id"),
                    thread = ChatThread(item.getString("thread_id"), item.optionalString("thread_title")),
                    title = item.getString("title"),
                    message = item.getString("message"),
                    unread = item.isNull("read_at"),
                )
            },
            page.optionalString("next_cursor"),
        )
    }

    suspend fun updateInbox(id: String, done: Boolean? = null, read: Boolean? = null) {
        val changes = JSONObject()
        if (done != null) changes.put("done", done)
        if (read != null) changes.put("read", read)
        request("/api/inbox/${Uri.encode(id)}", changes, method = "PATCH")
    }

    suspend fun schedules(cursor: String?): WorkspacePage<ScheduleEntry> {
        val page = request("/api/schedules?limit=30" + cursor.query())
        return WorkspacePage(
            page.getJSONArray("items").objects().map { item ->
                ScheduleEntry(
                    id = item.getString("schedule_id"),
                    name = item.getString("name"),
                    prompt = item.getString("prompt"),
                    nextAt = item.optionalString("next_at"),
                    status = item.getString("status"),
                    version = item.getInt("version"),
                )
            },
            page.optionalString("next_cursor"),
        )
    }

    suspend fun setScheduleEnabled(schedule: ScheduleEntry, enabled: Boolean) {
        val status = if (enabled) "enabled" else "paused"
        request(
            "/api/schedules/${Uri.encode(schedule.id)}",
            JSONObject().put("status", status).put("expected_version", schedule.version),
            method = "PATCH",
        )
    }

    suspend fun create(modelId: String? = null): ChatThread {
        val body = JSONObject()
        if (modelId != null) body.put("defaults", JSONObject().put("default_model_id", modelId))
        return request("/api/threads", body).thread()
    }

    suspend fun changeModel(id: String, version: Int, modelId: String?): ChatModelConfiguration {
        val patch = JSONObject().put("default_model_id", modelId ?: JSONObject.NULL)
        return request(
            "${threadPath(id)}/configuration",
            JSONObject().put("expected_version", version).put("patch", patch),
            method = "PATCH",
        ).getJSONObject("configuration").modelConfiguration()
    }

    suspend fun details(id: String): ChatDetails {
        val data = request(threadPath(id))
        val thread = data.getJSONObject("thread")
        val activity = thread.getJSONObject("root_activity")
        val model = data.optJSONObject("model_display")
        val configuration = thread.getJSONObject("configuration").modelConfiguration()
        val actions = data.getJSONArray("available_actions")
        val allowed = List(actions.length()) { actions.getString(it) }
        return ChatDetails(
            thread.thread(),
            model?.optionalString("model_name") ?: model?.optionalString("agent_name"),
            configuration,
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

    suspend fun attachmentBitmap(attachment: ChatAttachment): Bitmap = withContext(Dispatchers.IO) {
        val path = "${threadPath(attachment.threadId)}/attachments/${Uri.encode(attachment.id)}"
        connection(path, "GET", "application/octet-stream") { connection ->
            val data = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > 10 * 1024 * 1024) throw ChatRequestException()
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) throw ChatRequestException()
            options.inJustDecodeBounds = false
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2048) {
                options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
            }
            BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: throw ChatRequestException()
        }
    }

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

    private fun JSONObject.modelConfiguration(): ChatModelConfiguration {
        val source = optJSONObject("agent_source")
        return ChatModelConfiguration(
            version = optInt("version"),
            agentId = source?.optionalString("id"),
            canChange = source?.optString("kind") == "agent",
            modelId = optionalString("default_model_id"),
        )
    }

    private fun JSONObject.thread() = ChatThread(
        getString("thread_id"),
        optionalString("title") ?: optJSONObject("excerpt")?.optionalString("first_input"),
    )

    private fun JSONObject.historyThread(): HistoryThread {
        val thread = getJSONObject("thread")
        val activity = thread.getJSONObject("root_activity").getString("state")
        val outcome = thread.optJSONObject("last_execution")?.optionalString("status")
        val status = when {
            !isNull("pending_decision") -> HistoryStatus.Waiting
            activity == "preparing" -> HistoryStatus.Preparing
            activity == "running" -> HistoryStatus.Running
            optBoolean("waiting_worker") -> HistoryStatus.Waiting
            optInt("active_worker_count") > 0 -> HistoryStatus.Running
            outcome == "failed" -> HistoryStatus.Failed
            outcome == "unknown" -> HistoryStatus.Unknown
            else -> null
        }
        val source = thread.getJSONObject("configuration").getJSONObject("agent_source").getString("kind")
        return HistoryThread(
            thread = thread.thread(),
            projectId = thread.getJSONObject("configuration").optionalString("project_id"),
            projectName = getString("project_name"),
            touchedAt = thread.optionalString("touched_at") ?: thread.getString("created_at"),
            status = status,
            metadataVersion = thread.getInt("metadata_version"),
            role = thread.getString("role"),
            source = source,
            child = !thread.isNull("parent_thread_id"),
            memory = !thread.isNull("memory_scope"),
            scheduled = !thread.isNull("schedule_id"),
            appOwned = !thread.isNull("app_id"),
            archived = thread.getBoolean("archived"),
            inactive = activity == "inactive",
            pending = !isNull("pending_decision"),
            autoFollowup = thread.optBoolean("auto_followup"),
            pinned = thread.optBoolean("pinned"),
            starred = thread.optBoolean("starred"),
            unread = thread.optBoolean("unread"),
            readReceipt = if (thread.optBoolean("unread") && thread.getString("role") != "worker") {
                HistoryReadReceipt(
                    thread.getString("thread_id"), thread.getLong("read_state_version"),
                    thread.optJSONObject("completion")?.getLong("version") ?: 0L,
                )
            } else null,
            gitBranch = optionalString("git_branch"),
            gitDetached = optBoolean("git_detached"),
            links = optJSONArray("url_links").objects().mapNotNull { it.historyLink() },
            remoteHost = optBoolean("default_device_remote"),
            hostName = optionalString("default_device_name"),
            additionalHosts = optInt("additional_device_count"),
            activeWorkers = optInt("active_worker_count"),
        )
    }

    private fun JSONObject.historyLink(): HistoryLink? {
        val url = getString("url")
        val uri = Uri.parse(url)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (uri.scheme != "http" && uri.scheme != "https") return null
        val artifact = optJSONObject("artifact")
        val label = if (artifact == null) {
            optionalString("label") ?: host.removePrefix("www.")
        } else {
            val prefix = if (artifact.getString("kind") == "mr") "!" else "#"
            prefix + artifact.getInt("number")
        }
        return HistoryLink(url, label, artifact?.optionalString("title"))
    }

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
