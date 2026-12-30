package com.saurlax.a13ngo.hui

import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A conversation thread returned by HUI. */
data class HuiThread(
    val id: String, val title: String?,
    val version: Int = 0, val pinned: Boolean = false, val starred: Boolean = false,
    val archived: Boolean = false, val project: String? = null, val active: Boolean = false,
    val model: String? = null, val configurationVersion: Int = 0, val agent: String? = null,
    val receipt: String? = null, val canChangeModel: Boolean = false,
    val canRun: Boolean = true, val modelLabel: String? = null, val controls: HuiControls = HuiControls(),
    val history: HuiHistory? = null, val awaitingInput: Boolean = false,
)

data class HuiHistoryLink(val url: String, val label: String, val title: String?)

data class HuiHistory(
    val role: String, val source: String, val child: Boolean, val memory: Boolean,
    val scheduled: Boolean, val appOwned: Boolean, val autoFollowup: Boolean, val unread: Boolean,
    val readVersion: Long, val completionVersion: Long, val activity: String?, val outcome: String?,
    val pending: Boolean, val waitingWorker: Boolean, val activeWorkers: Int,
    val touchedAt: String, val projectName: String, val gitBranch: String?, val gitDetached: Boolean,
    val remoteHost: Boolean, val hostName: String?, val additionalHosts: Int, val links: List<HuiHistoryLink>,
)

data class HuiPage<T>(val items: List<T>, val next: String?)
data class HuiChoice(val id: String, val name: String, val description: String? = null, val external: Boolean = false,
    val defaultAgent: String? = null, val defaultModel: String? = null, val options: HuiModelOptions? = null,
)
data class HuiSetup(val needed: Boolean, val agent: String?, val project: String?)
data class HuiCatalog(val models: List<HuiChoice>, val agents: List<HuiChoice>)
data class HuiInboxItem(val id: String, val thread: String, val title: String, val message: String, val unread: Boolean)
data class HuiSchedule(val id: String, val name: String, val prompt: String, val status: String, val version: Int, val next: String?)
data class HuiTotals(val label: String, val requests: Long, val tokens: Long, val usd: String?, val unknown: Long)
data class HuiUsage(val summary: HuiTotals, val groups: List<HuiTotals>, val count: Int)
data class HuiOperation(val active: Boolean, val failure: String?, val suspended: Boolean = false)
enum class HuiEdit { Rename, Pin, Star, Archive, Agent, Model, Fork }

data class HuiLink(val title: String, val url: String)

sealed interface HuiContent {
    data class Text(val text: String, val truncated: Boolean = false, val sources: List<HuiLink> = emptyList()) : HuiContent
    data class Thinking(val text: String, val durationMs: Long? = null) : HuiContent
    data class Tool(
        val name: String?,
        val summary: String? = null,
        val arguments: String? = null,
        val output: String? = null,
        val outcome: String? = null,
        val durationMs: Long? = null,
    ) : HuiContent
}

data class HuiMessage(val key: String, val user: Boolean, val content: HuiContent)

/** The response status for a failed HUI request, when one was received. */
class HuiRequestException(val status: Int? = null) : IOException(
    status?.let { "HUI request failed with HTTP $it" } ?: "HUI request failed",
)

/** Conversation operations shared by Android and desktop. */
class HuiClient(private val endpoint: HuiEndpoint) {
    val origin: String get() = endpoint.origin

    private val http = if (URI(origin).host in setOf("127.0.0.1", "localhost", "[::1]")) localClient else remoteClient

    // HUI may close idle connections between interactions. Never replay a mutation.
    private val writes by lazy {
        http.newBuilder().retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS)).build()
    }

    fun status(): Int = http.newCall(request("/api/status").build()).execute().use { it.code }

    suspend fun history(cursor: String?, query: String = "", archived: Boolean = false): HuiPage<HuiThread> {
        val filter = if (query.isBlank()) "" else "&query=" + encodePath(query)
        val path = "/api/threads/activity?independent_only=true$filter"
        val pins = mutableListOf<HuiThread>()
        if (!archived && cursor == null) {
            var next: String? = null
            do {
                val page = jsonRequest("$path&limit=100&pinned=true" + cursorParam(next))
                pins += page.array("rows").map { it.historyThread() }
                next = page.string("next_cursor")
            } while (next != null)
        }
        val scope = if (archived) "archived_only=true&include_archived=true" else "pinned=false&include_active=true&include_pending=true&include_starred=true"
        val page = jsonRequest("$path&limit=30&$scope" + cursorParam(cursor))
        val rows = page.array("active_rows") + page.array("pending_rows") + page.array("starred_rows") + page.array("rows")
        val items = pins + rows.map { it.historyThread() }
        return HuiPage(items.distinctBy { it.id }, page.string("next_cursor"))
    }

    suspend fun detail(id: String): HuiThread {
        val detail = jsonRequest(threadPath(id))
        val thread = detail.historyThread()
        val actions = detail.getValue("available_actions").jsonArray
        return thread.copy(
            receipt = thread.receipt?.takeIf { JsonPrimitive("cancel") in actions },
            canRun = JsonPrimitive("run") in actions,
            awaitingInput = detail.array("deferred_requests").isNotEmpty(),
            modelLabel = detail.obj("model_display")?.string("model_name"),
        )
    }

    suspend fun setup(): HuiSetup {
        val data = jsonRequest("/api/setup")
        return HuiSetup(data.bool("needed"), data.string("default_agent"), data.string("default_project"))
    }

    suspend fun catalog(): HuiCatalog {
        val data = jsonRequest("/api/selectors")
        return HuiCatalog(
            data.array("models").map { HuiChoice(it.required("model_id"), it.required("name"), it.string("route"), options = it.modelOptions()) },
            data.array("agents").map {
                HuiChoice(it.required("agent_id"), it.required("name"), it.string("description"), it.string("kind") == "acp_agent",
                    defaultModel = it.string("model_id"))
            },
        )
    }

    suspend fun projects(): List<HuiChoice> = jsonArrayRequest("/api/projects").map {
        val project = it.jsonObject
        HuiChoice(project.required("project_id"), project.required("name"),
            defaultAgent = project.obj("defaults")?.string("agent"))
    }

    suspend fun edit(id: String, version: Int, action: HuiEdit, value: String?): HuiThread {
        val base = threadPath(id)
        val patch = buildJsonObject {
            when (action) {
                HuiEdit.Fork -> return jsonRequest("$base/fork", "{}").thread()
                HuiEdit.Rename -> put("title", requireNotNull(value))
                HuiEdit.Agent -> {
                    put("agent_id", requireNotNull(value))
                    put("default_model_id", JsonNull)
                }
                HuiEdit.Model -> put("default_model_id", value)
                HuiEdit.Pin -> put("pinned", requireNotNull(value).toBooleanStrict())
                HuiEdit.Star -> put("starred", requireNotNull(value).toBooleanStrict())
                HuiEdit.Archive -> put("archived", requireNotNull(value).toBooleanStrict())
            }
        }
        val section = if (action == HuiEdit.Model || action == HuiEdit.Agent) "configuration" else "metadata"
        return patchThread(base, section, version, patch)
    }

    suspend fun setControls(id: String, version: Int, controls: HuiControls): HuiThread =
        patchThread(threadPath(id), "configuration", version, buildJsonObject { put("model_controls", controls.json()) })

    private suspend fun patchThread(base: String, section: String, version: Int, patch: JsonObject): HuiThread {
        val body = buildJsonObject { put("expected_version", version); put("patch", patch) }
        return jsonRequest("$base/$section", body.toString(), "PATCH").thread()
    }

    suspend fun schedules(cursor: String?): HuiPage<HuiSchedule> {
        val data = jsonRequest("/api/schedules?limit=50" + cursorParam(cursor))
        return HuiPage(data.array("items").map {
            HuiSchedule(it.required("schedule_id"), it.required("name"), it.required("prompt"),
                it.required("status"), it.int("version"), it.string("next_at"))
        }, data.string("next_cursor"))
    }

    suspend fun setSchedule(id: String, version: Int, enabled: Boolean) {
        val body = buildJsonObject {
            put("expected_version", version)
            put("status", if (enabled) "enabled" else "paused")
        }
        jsonRequest("/api/schedules/" + encodePath(id), body.toString(), "PATCH")
    }

    suspend fun usage(days: Int, group: String, offset: Int): HuiUsage {
        val end = LocalDate.now(ZoneOffset.UTC).plusDays(1)
        val start = end.minusDays(days.toLong())
        val page = jsonRequest("/api/usage?start=$start&end=$end&group_by=${encodePath(group)}&order_by=tokens&offset=$offset&limit=25")
        fun JsonObject.totals(label: String) = HuiTotals(label, getValue("model_requests").jsonPrimitive.content.toLong(),
            getValue("total_tokens").jsonPrimitive.content.toLong(), string("model_cost_usd"), longOrNull("unknown_model_costs") ?: 0)
        val groups = page.array("groups").map { it.getValue("totals").jsonObject.totals(it.required("label")) }
        return HuiUsage(page.getValue("summary").jsonObject.totals("Total"), groups, page.int("group_count"))
    }

    suspend fun memory(project: String?): List<HuiChoice> {
        val query = project?.let { "?project_id=" + encodePath(it) }.orEmpty()
        return jsonArrayRequest("/api/memory/files$query").map {
            val entry = it.jsonObject
            val path = entry.required("path")
            HuiChoice(path, path, entry.string("description"))
        }
    }

    suspend fun memoryText(project: String?, path: String): String {
        val query = project?.let { "&project_id=" + encodePath(it) }.orEmpty()
        return jsonRequest("/api/memory/file?path=${encodePath(path)}$query").getValue("text").jsonPrimitive.content
    }

    suspend fun skills(thread: String?, agent: String?, project: String?): List<HuiChoice> {
        val page = if (thread != null) jsonRequest(threadPath(thread) + "/skills") else {
            val body = buildJsonObject {
                agent?.let { put("agent_id", it) }
                project?.let { put("project_id", it) }
            }
            jsonRequest("/api/threads/skills-preview", body.toString())
        }
        return page.array("items").map { HuiChoice(it.required("item_id"), it.required("name"), it.string("description")) }
    }

    suspend fun inbox(done: Boolean, cursor: String?): HuiPage<HuiInboxItem> {
        val before = cursor?.let { "&before=" + encodePath(it) }.orEmpty()
        val page = jsonRequest("/api/inbox?state=" + (if (done) "done" else "open") + before)
        return HuiPage(page.array("items").map {
            HuiInboxItem(it.required("item_id"), it.required("thread_id"), it.required("title"),
                it.string("message").orEmpty(), it.string("read_at") == null)
        }, page.string("next_cursor"))
    }

    suspend fun updateInbox(id: String, done: Boolean?, read: Boolean?) {
        val body = buildJsonObject {
            done?.let { put("done", it) }
            read?.let { put("read", it) }
        }
        jsonRequest("/api/inbox/" + encodePath(id), body.toString(), "PATCH")
    }

    /** Lists only ordinary conversation threads, matching Android's ChatApi. */
    suspend fun threads(): List<HuiThread> {
        val page = jsonRequest("/api/threads?limit=30")
        return page.array("threads").mapNotNull { item ->
            if (item.string("role") != "ordinary") return@mapNotNull null
            item.thread()
        }
    }

    /** Reads the first transcript page and projects HUI parts to UI-neutral content. */
    suspend fun transcript(threadId: String): List<HuiMessage> = transcriptPage(threadId, null).items

    suspend fun transcriptPage(threadId: String, cursor: String?): HuiPage<HuiMessage> {
        val page = jsonRequest("${threadPath(threadId)}/transcript?limit=50" + cursorParam(cursor))
        val entries = page.array("entries") + page.arrayOrEmpty("boundary_entries")
        val messages = entries
            .distinctBy { it.int("position") }
            .sortedBy { it.int("position") }
            .flatMap { entry ->
                val position = entry.int("position")
                val parts = entry.arrayOrEmpty("parts").mapIndexedNotNull { index, part ->
                    transcriptMessage("$position:$index", part)
                }
                parts + entry.arrayOrEmpty("failures").mapNotNull { failure ->
                    val id = failure.string("id") ?: return@mapNotNull null
                    val text = failure.string("message") ?: return@mapNotNull null
                    HuiMessage("failure:$id", false, HuiContent.Text(text))
                }
            }
        return HuiPage(messages.distinctBy { it.key }, page.string("next_cursor"))
    }

    suspend fun create(model: String? = null, agent: String? = null, project: String? = null, controls: HuiControls = HuiControls()): HuiThread {
        val defaults = buildJsonObject {
            model?.let { put("default_model_id", it) }
            if (controls != HuiControls()) put("model_controls", controls.json())
            agent?.let { put("agent_id", it) }
            project?.let { put("project_id", it) }
        }
        val body = buildJsonObject { if (defaults.isNotEmpty()) put("defaults", defaults) }
        return jsonRequest("/api/threads", body.toString(), "POST").thread()
    }

    suspend fun createThread(): HuiThread = create()

    suspend fun upload(thread: String, name: String, bytes: ByteArray): String {
        val path = threadPath(thread) + "/attachments?name=" + encodePath(name)
        val body = bytes.toRequestBody("application/octet-stream".toMediaType())
        return execute(request(path).post(body).build()).jsonObject.required("attachment_id")
    }

    suspend fun submit(threadId: String, text: String, attachments: List<String> = emptyList()): String {
        val parts = buildList {
            if (text.isNotEmpty()) add(JsonPrimitive(text))
            attachments.forEach { id -> add(buildJsonObject { put("attachment_id", id) }) }
        }
        val body = buildJsonObject { put("parts", JsonArray(parts)) }
        return jsonRequest("${threadPath(threadId)}/submit", body.toString(), "POST").required("receipt_id")
    }

    suspend fun submitText(threadId: String, text: String): String? = submit(threadId, text)

    suspend fun operation(receipt: String): HuiOperation {
        val data = jsonRequest("/api/operations/" + encodePath(receipt))
        val status = data.required("status")
        return HuiOperation(status in setOf("preparing", "running"), data.obj("failure")?.string("message"), status == "suspended")
    }

    suspend fun cancel(receipt: String) {
        val result = jsonRequest("/api/operations/${encodePath(receipt)}/cancel", "{}")
        if (!result.bool("accepted")) throw IOException("The operation could not be stopped.")
    }

    suspend fun awaitOperation(receiptId: String) {
        while (true) {
            val operation = operation(receiptId)
            if (!operation.active) {
                operation.failure?.let { throw IOException(it) }
                return
            }
            delay(1200)
        }
    }

    private fun threadPath(id: String) = "/api/threads/${encodePath(id)}"

    private fun transcriptMessage(key: String, part: JsonObject): HuiMessage? {
        val metadata = part.obj("metadata")
        if (metadata?.bool("display", true) == false) return null
        val attachment = metadata?.obj("harness_ui")?.obj("attachment")
        attachment?.string("name")?.let { return HuiMessage(key, true, HuiContent.Text(it)) }
        val kind = part.string("kind") ?: return null
        val user = kind == "user" || kind == "media"
        val text = part.string("text")
        val duration = part.longOrNull("duration_ms")
        val content = when (kind) {
            "user" -> HuiContent.Text(text ?: return null, part.bool("text_truncated"))
            "media" -> {
                val value = part.obj("value") ?: text?.let(::parseObject)
                val media = value?.string("url") ?: value?.string("media_type") ?: text ?: return null
                HuiContent.Text(media)
            }
            "assistant" -> HuiContent.Text(
                text ?: return null,
                part.bool("text_truncated"),
                citationLinks(part.arrayOrEmpty("citations")),
            )
            "thinking" -> HuiContent.Thinking(text ?: return null, duration)
            "tool_call" -> {
                val value = part["value"]
                val fields = value as? JsonObject
                HuiContent.Tool(
                    name = part.string("tool_name"),
                    summary = fields?.firstString("command", "CommandLine", "file_path", "path", "query", "url"),
                    arguments = formatValue(value),
                )
            }
            "tool_result", "retry" -> {
                val value = part["value"]
                val fields = value as? JsonObject
                val output = text
                    ?: part.arrayOrEmpty("content_parts").mapNotNull { it.jsonObject.string("text") }
                        .joinToString("\n").takeIf { it.isNotEmpty() }
                    ?: formatValue(value)
                val exit = (fields?.get("status") as? JsonObject)?.get("exit_code") ?: fields?.get("exit_code")
                val outcome = when {
                    kind == "retry" -> "retried"
                    (exit as? JsonPrimitive)?.intOrNull?.let { it != 0 } == true || fields?.bool("ok") == false -> "failed"
                    else -> part.string("outcome")
                }
                HuiContent.Tool(
                    name = part.string("tool_name"),
                    output = output,
                    outcome = outcome,
                    durationMs = duration,
                )
            }
            else -> return null
        }
        return HuiMessage(key, user, content)
    }

    private fun citationLinks(citations: List<JsonObject>): List<HuiLink> = citations.flatMap { citation ->
        citation.arrayOrEmpty("sources").mapNotNull { source ->
            val url = source.string("url")?.takeIf(::isWebUrl) ?: return@mapNotNull null
            HuiLink(source.string("title") ?: URI(url).host.orEmpty(), url)
        }
    }.distinctBy { it.url }

    private fun request(path: String) = Request.Builder().url(origin + path).apply {
        header("Accept", "application/json")
        endpoint.authorization?.let { header("Authorization", it) }
    }

    suspend fun deleteKey(reference: String) {
        execute(request("/api/auth/keys/" + encodePath(reference)).delete().build())
    }

    internal suspend fun optionalObject(path: String) = execute(request(path).build()).takeUnless { it is JsonNull }?.jsonObject

    internal suspend fun jsonPostArray(path: String) = execute(request(path).post(ByteArray(0).toRequestBody()).build()).jsonArray

    internal suspend fun jsonArrayRequest(path: String) = execute(request(path).build()).jsonArray

    internal suspend fun previewRequest(path: String, limit: Int) = execute(request(path).build(), limit * 6L + 256 * 1024).jsonObject

    internal suspend fun jsonRequest(path: String, body: String? = null, method: String = if (body == null) "GET" else "POST"): JsonObject {
        val payload = body?.toRequestBody("application/json".toMediaType())
        return execute(request(path).method(method, payload).build()).jsonObject
    }

    suspend fun attachmentBytes(thread: String, id: String): ByteArray = withContext(Dispatchers.IO) {
        val path = "${threadPath(thread)}/attachments/${encodePath(id)}"
        val req = request(path).header("Accept", "application/octet-stream").build()
        http.newCall(req).execute().use { response ->
            if (!response.isSuccessful) throw HuiRequestException(response.code)
            if (response.body.source().request(10L * 1024 * 1024 + 1)) throw HuiRequestException(413)
            response.body.bytes()
        }
    }

    suspend fun workspaceRequest(
        path: String, method: String, body: String?, maxBytes: Long? = null,
    ): String = withContext(Dispatchers.IO) {
        val payload = body?.toRequestBody("application/json".toMediaType())
            ?: if (method in setOf("POST", "PUT", "PATCH")) ByteArray(0).toRequestBody() else null
        val transport = if (method == "GET") http else writes
        transport.newCall(request(path).method(method, payload).build()).execute().use { response ->
            if (!response.isSuccessful) throw HuiRequestException(response.code)
            if (maxBytes != null && response.body.source().request(maxBytes + 1)) throw HuiRequestException(413)
            response.body.string()
        }
    }

    suspend fun <T> extensionPost(path: String, body: String, read: (String, String) -> T): T =
        withContext(Dispatchers.IO) {
            val request = request(path).post(body.toRequestBody("application/json".toMediaType())).build()
            writes.newBuilder().readTimeout(330, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw HuiRequestException(response.code)
                read(response.body.string(), response.header("Set-Cookie").orEmpty())
            }
        }

    private suspend fun execute(request: Request, maxBytes: Long? = null): JsonElement = withContext(Dispatchers.IO) {
        val transport = if (request.method == "GET") http else writes
        transport.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HuiRequestException(response.code)
            if (maxBytes != null && response.body.source().request(maxBytes + 1)) throw HuiRequestException(413)
            Json.parseToJsonElement(response.body.string())
        }
    }

    private companion object {
        val remoteClient = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
        val localClient = remoteClient.newBuilder().proxy(Proxy.NO_PROXY).build()
    }

    private fun cursorParam(cursor: String?) = cursor?.let { "&cursor=" + encodePath(it) }.orEmpty()

    internal fun encodePath(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun isWebUrl(value: String): Boolean = runCatching {
        URI(value).let { it.scheme in setOf("http", "https") && !it.host.isNullOrBlank() }
    }.getOrDefault(false)
}

private fun JsonObject.historyThread(): HuiThread {
    val t = getValue("thread").jsonObject
    val history = HuiHistory(
        role = t.string("role") ?: "ordinary",
        source = t.obj("configuration")?.obj("agent_source")?.string("kind").orEmpty(),
        child = t.string("parent_thread_id") != null,
        memory = t.string("memory_scope") != null,
        scheduled = t.string("schedule_id") != null,
        appOwned = t.string("app_id") != null,
        autoFollowup = t.bool("auto_followup"),
        unread = t.bool("unread"),
        readVersion = t.longOrNull("read_state_version") ?: 0,
        completionVersion = t.obj("completion")?.longOrNull("version") ?: 0,
        activity = t.obj("root_activity")?.string("state"),
        outcome = t.obj("last_execution")?.string("status"),
        pending = obj("pending_decision") != null,
        waitingWorker = bool("waiting_worker"),
        activeWorkers = int("active_worker_count"),
        touchedAt = t.string("touched_at") ?: t.string("created_at").orEmpty(),
        projectName = string("project_name").orEmpty(),
        gitBranch = string("git_branch"), gitDetached = bool("git_detached"),
        remoteHost = bool("default_device_remote"), hostName = string("default_device_name"),
        additionalHosts = int("additional_device_count"),
        links = array("url_links").mapNotNull { link ->
            val url = link.string("url") ?: return@mapNotNull null
            val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return@mapNotNull null }
            if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) return@mapNotNull null
            val artifact = link.obj("artifact")
            val label = if (artifact == null) link.string("label") ?: uri.host.removePrefix("www.")
                else (if (artifact.string("kind") == "mr") "!" else "#") + artifact.required("number")
            HuiHistoryLink(url, label, artifact?.string("title"))
        },
    )
    return t.thread().copy(history = history)
}

private fun JsonObject.thread(): HuiThread = HuiThread(
    id = string("thread_id") ?: error("HUI thread response has no thread_id"),
    title = string("title") ?: obj("excerpt")?.string("first_input"),
    version = int("metadata_version"), pinned = bool("pinned"), starred = bool("starred"), archived = bool("archived"),
    project = obj("configuration")?.string("project_id"),
    model = obj("configuration")?.string("default_model_id"),
    agent = obj("configuration")?.obj("agent_source")?.string("id"),
    canChangeModel = obj("configuration")?.obj("agent_source")?.string("kind") == "agent",
    controls = obj("configuration")?.obj("model_controls")?.let {
        HuiControls(it.string("thinking"), it.string("fast"), it.string("reasoning_mode"))
    } ?: HuiControls(),
    configurationVersion = obj("configuration")?.int("version") ?: 0,
    active = obj("root_activity")?.string("state") in setOf("running", "preparing"),
    receipt = obj("root_activity")?.string("receipt_id"),
)

internal fun JsonObject.required(name: String) = string(name) ?: error("HUI response has no $name")
internal fun JsonObject.string(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.bool(name: String, default: Boolean = false): Boolean = (get(name) as? JsonPrimitive)?.booleanOrNull ?: default
private fun JsonObject.longOrNull(name: String): Long? = (get(name) as? JsonPrimitive)?.longOrNull
private fun JsonObject.int(name: String): Int = (get(name) as? JsonPrimitive)?.intOrNull ?: 0
internal fun JsonObject.obj(name: String): JsonObject? = get(name) as? JsonObject
internal fun JsonObject.array(name: String): List<JsonObject> = (get(name) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
private fun JsonObject.arrayOrEmpty(name: String): List<JsonObject> = array(name)
private fun JsonObject.firstString(vararg names: String): String? = names.firstNotNullOfOrNull { string(it) }

private fun parseObject(value: String): JsonObject? = runCatching {
    Json.parseToJsonElement(value).jsonObject
}.getOrNull()

private fun formatValue(value: JsonElement?): String? = when (value) {
    null, JsonNull -> null
    is JsonPrimitive -> value.contentOrNull?.takeIf { it.isNotBlank() }
    else -> value.toString()
}
