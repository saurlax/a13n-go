package com.saurlax.a13ngo

import android.net.Uri
import okio.Buffer
import okio.source
import okio.utf8Size
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val FILES_PAGE = 100
internal const val FILES_TEXT_LIMIT = 512 * 1024
private const val DIFF_LIMIT = 2 * 1024 * 1024

internal data class FilesRoot(val path: String, val project: String? = null)
internal data class FilesAccess(val files: Boolean, val git: Boolean, val roots: List<FilesRoot>)

internal suspend fun ChatApi.filesAccess(threadId: String?): FilesAccess {
    val features = request("/api/status").getJSONObject("features")
    val files = features.optBoolean("host_files")
    val git = features.optBoolean("host_git")
    val roots = buildList {
        if (!files && !git) return@buildList
        if (threadId != null) {
            val config = request("/api/threads/${Uri.encode(threadId)}").getJSONObject("thread").getJSONObject("configuration")
            if (!config.optBoolean("working_directories_available", true)) return@buildList
            val paths = config.getJSONArray("local_roots")
            for (i in 0 until paths.length()) add(FilesRoot(paths.getString(i)))
        } else {
            val projects = JSONArray(response("/api/projects", null, "GET"))
            for (i in 0 until projects.length()) {
                val project = projects.getJSONObject(i)
                val paths = project.getJSONArray("roots")
                for (j in 0 until paths.length()) add(FilesRoot(paths.getString(j), project.getString("name")))
            }
        }
    }
    return FilesAccess(files, git, roots)
}

internal data class FilesLocation(
    val path: String,
    val git: Boolean,
    val root: String? = null,
    val offset: Int = 0,
    val revision: String? = null,
)

internal enum class FilesKind(val label: Int) {
    Folder(R.string.nfiles_folder), File(R.string.nfiles_file), Link(R.string.nfiles_link), Other(R.string.nfiles_other),
    Staged(R.string.nfiles_staged), Unstaged(R.string.nfiles_unstaged), Untracked(R.string.nfiles_untracked),
}

internal data class FilesEntry(
    val path: String,
    val kind: FilesKind,
    val revision: String? = null,
    val size: Long = 0,
    val detail: String? = null,
)

internal data class FilesPage(
    val directory: String,
    val revision: String,
    val entries: List<FilesEntry>,
    val next: Int?,
    val repository: String? = null,
    val branch: String? = null,
    val notice: Int? = null,
)

private fun JSONObject.nextOffset(offset: Int): Int? {
    if (isNull("next_offset")) return null
    val next = getInt("next_offset")
    if (next != offset + FILES_PAGE || next >= 10_000) throw JSONException("Invalid page offset")
    return next
}

private fun String.childPrefix() = if (startsWith('/')) trimEnd('/') + "/" else trimEnd('\\') + "\\"

internal suspend fun ChatApi.filesPage(location: FilesLocation): FilesPage {
    val query = "path=${Uri.encode(location.path)}&limit=$FILES_PAGE&offset=${location.offset}"
    if (!location.git) {
        val revision = location.revision?.let { "&revision=${Uri.encode(it)}" }.orEmpty()
        val page = request("/api/host/files?$query$revision")
        val directory = page.getString("resolved_path")
        if (location.root != null && directory != location.path) throw ChatRequestException(409)
        val entries = page.getJSONArray("entries")
        val prefix = directory.childPrefix()
        val rows = List(entries.length()) { index ->
            val entry = entries.getJSONObject(index)
            val path = entry.getString("path")
            val name = path.removePrefix(prefix)
            if (name == path || name.isEmpty() || name == "." || name == ".." || prefix.last() in name) {
                throw JSONException("Not a direct child")
            }
            val kind = when (entry.getString("kind")) {
                "directory" -> FilesKind.Folder
                "file" -> FilesKind.File
                "symlink" -> FilesKind.Link
                else -> FilesKind.Other
            }
            FilesEntry(path, kind, entry.getString("revision"), entry.getLong("size"))
        }
        return FilesPage(directory, page.getJSONObject("directory").getString("revision"), rows, page.nextOffset(location.offset))
    }

    val discovery = request("/api/host/git/repository?path=${Uri.encode(location.path)}")
    val directory = discovery.getString("path")
    if (location.root != null && directory != location.path) throw ChatRequestException(409)
    if (discovery.getString("state") != "repository") {
        return FilesPage(directory, "", emptyList(), null, notice = R.string.nfiles_no_repo)
    }
    val repository = discovery.getJSONObject("repository").getString("root")
    val scope = location.root ?: directory
    val prefix = repository.childPrefix()
    // Git status is repository-wide even when the chosen root is a subdirectory.
    val relative = when {
        repository == scope || repository.startsWith(scope.childPrefix()) -> ""
        scope.startsWith(prefix) -> scope.removePrefix(prefix).replace(prefix.last(), '/') + "/"
        else -> throw ChatRequestException(409)
    }
    val revision = location.revision?.let { "&expected_revision=${Uri.encode(it)}" }.orEmpty()
    // Supplying thread_id would cause the server to record an observed branch.
    val page = request("/api/host/git/status?$query$revision")
    val repo = page.getJSONObject("repository")
    if (repo.getString("root") != repository) throw ChatRequestException(409)
    val entries = page.getJSONArray("entries")
    val rows = buildList {
        for (i in 0 until entries.length()) {
            val change = entries.getJSONObject(i)
            val path = change.getString("path")
            if (!path.startsWith(relative)) continue
            if (!change.isNull("original_path") && !change.getString("original_path").startsWith(relative)) continue
            when (change.getString("kind")) {
                "untracked" -> add(FilesEntry(path, FilesKind.Untracked))
                "tracked", "conflicted" -> {
                    val index = change.getString("index_status")
                    val worktree = change.getString("worktree_status")
                    if (index != ".") add(FilesEntry(path, FilesKind.Staged, detail = index))
                    if (worktree != ".") add(FilesEntry(path, FilesKind.Unstaged, detail = worktree))
                }
            }
        }
    }
    val branch = if (!repo.isNull("branch")) repo.getString("branch") else repo.optString("head_oid", "").take(10)
    return FilesPage(directory, page.getString("revision"), rows, page.nextOffset(location.offset), repository, branch)
}

internal data class FilesPreview(val text: String = "", val notice: Int? = null)

// A JSON string can expand a single byte into six characters (\uXXXX). Leave room
// for the repository, file metadata and paths, but never buffer an unbounded body.
private fun ChatApi.previewResponse(path: String, limit: Int): JSONObject =
    connection(path, "GET", "application/json") { http ->
        val max = limit * 6L + 256 * 1024
        val buffer = Buffer()
        http.inputStream.source().use { source ->
            while (source.read(buffer, minOf(8192L, max + 1 - buffer.size)) != -1L) {
                if (buffer.size > max) throw ChatRequestException(413)
            }
        }
        JSONObject(buffer.readUtf8())
    }

internal suspend fun ChatApi.filesPreview(entry: FilesEntry, repository: String?): FilesPreview {
    val path = Uri.encode(entry.path)
    val result = if (repository == null) {
        if (entry.size > FILES_TEXT_LIMIT) return FilesPreview(notice = R.string.nfiles_large)
        previewResponse("/api/host/files/text?path=$path&expected_revision=${Uri.encode(entry.revision)}", FILES_TEXT_LIMIT).also {
            if (it.getString("resolved_path") != entry.path) throw ChatRequestException(409)
        }
    } else {
        val comparison = when (entry.kind) {
            FilesKind.Staged -> "staged"
            FilesKind.Unstaged -> "unstaged"
            FilesKind.Untracked -> "untracked"
            else -> throw JSONException("Invalid comparison")
        }
        // A status revision is not a diff revision. The first diff has no expected_revision.
        previewResponse("/api/host/git/diff?repository_path=${Uri.encode(repository)}&path=$path&comparison=$comparison", DIFF_LIMIT).also {
            if (it.getJSONObject("repository").getString("root") != repository || it.getString("path") != entry.path ||
                it.getString("comparison") != comparison
            ) throw ChatRequestException(409)
        }
    }
    return when (result.getString("presentation")) {
        "binary" -> FilesPreview(notice = R.string.nfiles_binary)
        "too_large" -> FilesPreview(notice = R.string.nfiles_large)
        "unchanged" -> FilesPreview(notice = R.string.nfiles_unchanged)
        "text" -> {
            val text = result.getString("text")
            val limit = if (repository == null) FILES_TEXT_LIMIT else DIFF_LIMIT
            if (text.length > limit || text.utf8Size() > limit) throw ChatRequestException(413)
            if (text.isEmpty()) FilesPreview(notice = R.string.nfiles_empty_file) else FilesPreview(text)
        }
        else -> throw JSONException("Unknown presentation")
    }
}
