package com.saurlax.a13ngo.ui.workspace

import androidx.compose.runtime.*
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.json.JSONArray
import org.json.JSONObject

internal const val resourceSources = "/api/configuration/sources"

internal data class ResourceSource(
    val kind: String,
    val id: String,
    val path: String,
    val digest: String,
    val writable: Boolean,
    val siblings: Int,
) {
    val endpoint get() = "$resourceSources/${encodePath(path).replace("%2F", "/")}"
    val server get() = "/api/mcp/${encodePath(id)}"
}

internal suspend fun WorkspaceApi.resourceSources(): List<ResourceSource> {
    val sources = request(resourceSources).getJSONArray("sources")
    return buildList {
        for (i in 0 until sources.length()) {
            val item = sources.getJSONObject(i)
            val ids = item.getJSONArray("resource_ids")
            val kind = item.getString("resource_kind")
            for (j in 0 until ids.length().coerceAtLeast(1)) {
                add(ResourceSource(kind, if (ids.length() == 0) "" else ids.getString(j), item.getString("relative_path"),
                    item.getString("source_digest"), item.getBoolean("writable"), ids.length()))
            }
        }
    }
}

internal data class ResourceLabel(val name: String, val detail: String)

internal suspend fun WorkspaceApi.resourceLabels(): Map<String, ResourceLabel> {
    val selectors = request("/api/selectors")
    val projects = JSONArray(response("/api/projects", null, "GET"))
    return buildMap {
        fun collect(items: JSONArray?, key: String, detail: String) {
            if (items == null) return
            for (index in 0 until items.length()) {
                val row = items.getJSONObject(index)
                val roots = row.optJSONArray(detail)
                val summary = if (roots == null) row.optString(detail) else (0 until roots.length()).joinToString(" · ") { roots.getString(it) }
                put(row.getString(key), ResourceLabel(row.getString("name"), summary))
            }
        }
        collect(projects, "project_id", "roots")
        collect(selectors.optJSONArray("models"), "model_id", "route")
        collect(selectors.optJSONArray("agents"), "agent_id", "description")
        collect(selectors.optJSONArray("environments"), "profile_id", "description")
        for (key in listOf("mcp_servers", "harness_plugins", "environment_run_extensions")) {
            collect(selectors.optJSONArray(key), "resource_id", "source_path")
        }
    }
}

internal fun resourcePrefix(kind: String) = when (kind) {
    "environment_profile" -> "environment-"
    "mcp_server" -> "mcp-"
    "acp_agent" -> "acp-"
    else -> "$kind-"
}

internal fun newResource(kind: String) = ResourceDraft(kind, null, buildMap {
    put("schema_version", if (kind == "mcp_server") "2" else "1")
    put("kind", kind)
    put("id", resourcePrefix(kind))
    when (kind) {
        "agent" -> put("capabilities", listOf("skills", "compaction", "handoff", "runtime_context").map { mapOf("capability" to it) })
        "environment_profile" -> {
            put("provider_key", "local_envd")
            put("adapter_key", "a13n.local-envd-project-root")
        }
        "acp_agent" -> put("preset", "custom")
        "mcp_server" -> put("transport", mapOf("url" to ""))
    }
})

internal class ResourceFailure(val label: StringResource) : Exception()

internal typealias ResourceMap = Map<String, Any?>

@Suppress("UNCHECKED_CAST")
internal fun Any?.resourceMap(): ResourceMap = this as? ResourceMap ?: emptyMap()

private fun ResourceMap.replacing(path: String, value: Any?): ResourceMap {
    val key = path.substringBefore('.')
    val replacement = if (key == path) value else this[key].resourceMap().replacing(path.substringAfter('.'), value)
    return if (replacement == null) this - key else this + (key to replacement)
}

internal class ResourceDraft(
    val kind: String,
    val source: ResourceSource?,
    val initial: ResourceMap,
    val nameEditable: Boolean = true,
    val toolDigest: String? = null,
    val omittedSecrets: Boolean = false,
    originalText: String? = null,
) {
    var data by mutableStateOf(initial)
    var raw by mutableStateOf<String?>(null)
    var text by mutableStateOf(originalText)
    val invalid = mutableStateMapOf<String, Boolean>()
    var dirty by mutableStateOf(false)
    val connection get() = source != null && kind == "mcp_server" && toolDigest == null
    fun field(path: String): Any? = if ('.' in path) data[path.substringBefore('.')].resourceMap()[path.substringAfter('.')] else data[path]
    fun set(path: String, value: Any?) {
        data = data.replacing(path, value)
        text = null
        dirty = true
    }

    fun candidate(): ResourceMap {
        if (invalid.isNotEmpty()) throw ResourceFailure(Res.string.cr_invalid)
        val candidate = raw?.let { parseConfig(it) } ?: data
        if (kind != "root" && toolDigest == null) {
            val id = candidate["id"] as? String ?: ""
            if (candidate["kind"] != kind || (source != null && source.id != id) ||
                id.length > 128 || !id.startsWith(resourcePrefix(kind)) || !id.matches(ResourceId)) {
                throw ResourceFailure(Res.string.cr_bad_id)
            }
            if ((candidate["name"] as? String).isNullOrBlank()) throw ResourceFailure(Res.string.cr_bad_name)
            if (!nameEditable && candidate["name"] != initial["name"]) throw ResourceFailure(Res.string.cr_fixed_name)
        }
        return candidate
    }
}

private val ResourceId = Regex("[a-z][a-z0-9]*(?:-[a-z0-9]+)+")

// MCP source text is intentionally unavailable. Keep saved entries opaque; never fetch or
// copy their values. Translate only the transport boundary, not unrelated YAML fields.
private fun JSONObject.toResourceMap(): ResourceMap = buildMap {
    for (key in keys()) {
        val value = get(key)
        when (value) {
            JSONObject.NULL -> Unit
            is JSONObject -> put(key, value.toResourceMap())
            is JSONArray -> put(key, List(value.length()) { value.getString(it) })
            else -> put(key, value)
        }
    }
}

internal suspend fun WorkspaceApi.openResource(source: ResourceSource, copy: Boolean, tools: Boolean, copyName: String): ResourceDraft {
    if (tools) {
        val policy = request("${source.server}/tools")
        return ResourceDraft(source.kind, source, policy.toResourceMap().filterKeys { it in toolFields },
            toolDigest = policy.getString("resource_digest"))
    }
    var nameEditable = true
    var omitted = false
    var original: String? = null
    val data = if (source.kind == "mcp_server") {
        val view = request("${source.server}/connection")
        if (view.getString("source_digest") != source.digest) throw ResourceFailure(Res.string.cr_conflict)
        nameEditable = copy || view.getBoolean("name_editable")
        val fields = view.toResourceMap() - setOf("writable", "source_digest", "name_editable")
        val transport = fields["transport"].resourceMap() - "kind"
        val key = if ("url" in transport) "headers" else "environment"
        val values = buildMap<String, Any?> {
            for ((name, entry) in transport[key].resourceMap()) {
                val item = entry.resourceMap()
                if (item["kind"] == "saved") {
                    if (copy) omitted = true else put(name, mapOf("kind" to "keep_saved"))
                } else put(name, item - "kind")
            }
        }
        val policy = if (copy) request("${source.server}/tools").toResourceMap().filterKeys { it == "tools" } else emptyMap()
        fields + policy + mapOf("schema_version" to "2", "kind" to source.kind, "id" to source.id,
            "transport" to (transport + (key to values)))
    } else {
        val view = request(source.endpoint)
        if (view.getString("source_digest") != source.digest) throw ResourceFailure(Res.string.cr_conflict)
        val content = view.getString("content")
        original = content
        parseConfig(content)
    }
    if (!copy) return ResourceDraft(source.kind, source, data, nameEditable, originalText = original)
    return ResourceDraft(source.kind, null, data + mapOf("id" to "${source.id}-copy", "name" to "${data["name"]} $copyName"), omittedSecrets = omitted)
}

private val toolFields = setOf("authority", "tool_prefix", "tools")

private fun ResourceDraft.connectionBody(candidate: ResourceMap): JSONObject {
    val transport = candidate["transport"].resourceMap()
    val remote = "url" in transport
    val key = if (remote) "headers" else "environment"
    val entries = transport[key].resourceMap().mapValues { (name, value) ->
        val item = value.resourceMap()
        when {
            value is String -> mapOf("kind" to "value", "value" to value)
            item.keys == setOf("env") -> item + ("kind" to "env")
            item == mapOf("kind" to "keep_saved") && initial["transport"].resourceMap()[key].resourceMap()[name] == item -> item
            else -> throw ResourceFailure(Res.string.cr_invalid)
        }
    }
    if (candidate["schema_version"] != initial["schema_version"] ||
        (key in transport && transport[key] !is Map<*, *>) || "kind" in transport ||
        (transport[if (remote) "url" else "command"] as? String).isNullOrBlank()) throw ResourceFailure(Res.string.cr_invalid)
    val fields = candidate - setOf("schema_version", "kind", "id")
    return JSONObject(fields + ("transport" to (transport + mapOf(key to entries, "kind" to if (remote) "http" else "stdio"))))
        .put("expected_source_digest", source!!.digest)
}

internal data class ResourceReview(
    val path: String,
    val source: ResourceSource?,
    val endpoint: String,
    val body: JSONObject,
    val changes: List<String>,
    val validated: Boolean,
    val id: String,
)

internal suspend fun WorkspaceApi.ensureCurrent(source: ResourceSource?, path: String, id: String) {
    val sources = resourceSources()
    if (if (source == null) sources.any { it.path == path || it.id == id } else source !in sources) {
        throw ResourceFailure(if (source == null) Res.string.cr_exists else Res.string.cr_conflict)
    }
}

internal suspend fun WorkspaceApi.reviewResource(draft: ResourceDraft): ResourceReview {
    val data = draft.candidate()
    val source = draft.source
    val id = source?.id ?: data["id"].toString()
    val directory = when (draft.kind) {
        "environment_profile" -> "extensions"
        "mcp_server" -> "mcp"
        else -> "${draft.kind}s"
    }
    val filename = if (draft.kind == "model" || draft.kind == "agent") id.removePrefix(resourcePrefix(draft.kind)) else id
    val path = source?.path ?: "$directory/$filename.yaml"
    ensureCurrent(source, path, id)
    val before = if (source == null) emptyMap() else draft.initial
    val changes = buildList {
        for (key in before.keys + data.keys) {
            if (before[key] == data[key] && before.containsKey(key) == data.containsKey(key)) continue
            if (key == "defaults" && data[key] is Map<*, *>) {
                val from = before[key].resourceMap()
                val to = data[key].resourceMap()
                for (field in from.keys + to.keys) {
                    if (from[field] == to[field] && from.containsKey(field) == to.containsKey(field)) continue
                    val value = to[field]
                    add(if (field in setOf("agent", "project", "environment_profile") && value is String) {
                        "defaults.$field → $value"
                    } else "defaults.$field")
                }
            } else if (key in setOf("id", "name", "model", "provider_key", "adapter_key") && data[key] is String) {
                add("$key → ${data[key]}")
            } else add(key)
        }
    }
    if (draft.connection) return ResourceReview(path, source, "${source!!.server}/connection", draft.connectionBody(data), changes, false, id)
    if (draft.toolDigest != null) {
        if (!toolFields.containsAll(data.keys) || (data["tools"] != null && data["tools"] !is List<*>)) throw ResourceFailure(Res.string.cr_invalid)
        val body = JSONObject(data).put("resource_digest", draft.toolDigest)
        if (!body.has("tools")) body.put("tools", JSONObject.NULL)
        return ResourceReview(path, source, "${source!!.server}/tools", body, changes, false, id)
    }
    val content = draft.raw ?: draft.text ?: dumpConfig(data)
    val body = JSONObject().put("content", content)
    if (source != null) body.put("expected_source_digest", source.digest)
    request("/api/configuration/validate?path=${encodePath(path)}", body).getString("candidate_digest")
    return ResourceReview(path, source, "$resourceSources/${encodePath(path).replace("%2F", "/")}", body, changes, true, id)
}
