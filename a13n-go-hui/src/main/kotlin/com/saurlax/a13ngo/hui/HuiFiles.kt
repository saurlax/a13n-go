package com.saurlax.a13ngo.hui

import kotlinx.serialization.json.*

data class HuiFile(
    val path: String, val kind: String, val revision: String? = null,
    val size: Long = 0, val repository: String? = null,
)
data class HuiDirectory(val items: List<HuiFile>, val next: Int?, val revision: String, val label: String)

private fun String.prefix() = if (startsWith('/')) trimEnd('/') + "/" else trimEnd('\\') + "\\"
private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
private fun JsonObject.offset(current: Int): Int? = get("next_offset")?.jsonPrimitive?.intOrNull?.also {
    require(it == current + 100 && it <= 10000) { "Invalid directory offset" }
}

suspend fun HuiClient.fileRoots(thread: String?): List<HuiFile> {
    val features = jsonRequest("/api/status").getValue("features").jsonObject
    val files = features["host_files"]?.jsonPrimitive?.boolean == true
    val git = features["host_git"]?.jsonPrimitive?.boolean == true
    if (!files && !git) return emptyList()
    val paths = if (thread == null) {
        jsonArrayRequest("/api/projects").flatMap { it.jsonObject.getValue("roots").jsonArray }
    } else {
        val config = jsonRequest("/api/threads/" + encodePath(thread)).getValue("thread").jsonObject.getValue("configuration").jsonObject
        if (config["working_directories_available"]?.jsonPrimitive?.boolean == false) return emptyList()
        config.getValue("local_roots").jsonArray
    }
    return paths.distinct().flatMap {
        val path = it.jsonPrimitive.content
        buildList {
            if (files) add(HuiFile(path, "root"))
            if (git) add(HuiFile(path, "changes"))
        }
    }
}

suspend fun HuiClient.directory(file: HuiFile, offset: Int, revision: String?): HuiDirectory {
    val query = "path=${encodePath(file.path)}&limit=100&offset=$offset"
    if (file.kind == "changes") return changes(file.path, query, offset, revision)
    val version = revision?.let { "&revision=" + encodePath(it) }.orEmpty()
    val data = jsonRequest("/api/host/files?$query$version")
    val directory = data.text("resolved_path")
    if (file.kind != "root" && directory != file.path) throw HuiRequestException(409)
    val prefix = directory.prefix()
    val rows = data.getValue("entries").jsonArray.map {
        val entry = it.jsonObject
        val path = entry.text("path")
        val name = path.removePrefix(prefix)
        require(name != path && name !in setOf("", ".", "..") && prefix.last() !in name) { "Invalid directory entry" }
        HuiFile(path, entry.text("kind"), entry.text("revision"), entry.getValue("size").jsonPrimitive.long)
    }
    return HuiDirectory(rows, data.offset(offset), data.getValue("directory").jsonObject.text("revision"), directory)
}

private suspend fun HuiClient.changes(path: String, query: String, offset: Int, revision: String?): HuiDirectory {
    val discovery = jsonRequest("/api/host/git/repository?path=" + encodePath(path))
    if (discovery.text("state") != "repository") return HuiDirectory(emptyList(), null, "", "No Git repository")
    val root = discovery.getValue("repository").jsonObject.text("root")
    val scope = discovery.text("path")
    val prefix = root.prefix()
    // Git status covers the whole repository, even for a workspace scoped to a subdirectory.
    val relative = when {
        root == scope || root.startsWith(scope.prefix()) -> ""
        scope.startsWith(prefix) -> scope.removePrefix(prefix).replace(prefix.last(), '/') + "/"
        else -> throw HuiRequestException(409)
    }
    val version = revision?.let { "&expected_revision=" + encodePath(it) }.orEmpty()
    val status = jsonRequest("/api/host/git/status?$query$version")
    val repo = status.getValue("repository").jsonObject
    if (repo.text("root") != root) throw HuiRequestException(409)
    val rows = buildList {
        for (value in status.getValue("entries").jsonArray) {
            val change = value.jsonObject
            val name = change.text("path")
            if (!name.startsWith(relative)) continue
            if (change["original_path"]?.jsonPrimitive?.contentOrNull?.startsWith(relative) == false) continue
            when (change.text("kind")) {
                "untracked" -> add(HuiFile(name, "untracked", repository = root))
                "tracked", "conflicted" -> {
                    if (change.text("index_status") != ".") add(HuiFile(name, "staged", repository = root))
                    if (change.text("worktree_status") != ".") add(HuiFile(name, "unstaged", repository = root))
                }
            }
        }
    }
    return HuiDirectory(rows, status.offset(offset), status.text("revision"), repo["branch"]?.jsonPrimitive?.contentOrNull ?: root)
}

suspend fun HuiClient.preview(file: HuiFile): String {
    val path = encodePath(file.path)
    val limit = if (file.repository == null) 512 * 1024 else 2 * 1024 * 1024
    val result = if (file.repository == null) {
        require(file.kind == "file" && file.size <= limit) { "Only text files up to 512 KiB can be previewed." }
        val revision = encodePath(requireNotNull(file.revision))
        previewRequest("/api/host/files/text?path=$path&expected_revision=$revision", limit).also {
            if (it.text("resolved_path") != file.path) throw HuiRequestException(409)
        }
    } else {
        require(file.kind in setOf("staged", "unstaged", "untracked"))
        val repository = encodePath(file.repository)
        previewRequest("/api/host/git/diff?repository_path=$repository&path=$path&comparison=${file.kind}", limit).also {
            if (it.getValue("repository").jsonObject.text("root") != file.repository ||
                it.text("path") != file.path || it.text("comparison") != file.kind) throw HuiRequestException(409)
        }
    }
    return when (result.text("presentation")) {
        "binary" -> "Binary file"
        "too_large" -> "Too large to preview"
        "unchanged" -> "No changes"
        "text" -> result.text("text").also {
            if (it.length > limit || it.encodeToByteArray().size > limit) throw HuiRequestException(413)
        }.ifEmpty { "Empty file" }
        else -> error("Unsupported preview format")
    }
}
