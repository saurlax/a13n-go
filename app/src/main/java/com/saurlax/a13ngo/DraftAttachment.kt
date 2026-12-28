package com.saurlax.a13ngo

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import android.system.Os
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal const val MAX_DRAFT_FILES = 8
internal const val MAX_DRAFT_BYTES = 20 * 1024 * 1024
private const val MAX_FILE_BYTES = 10 * 1024 * 1024
private const val BLOCK_SIZE = 64 * 1024
private val mimePattern = Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+")
private val unsafeName = Regex("[\\p{Cc}\\p{Cf}/\\\\]")

class AttachmentCameraProvider : FileProvider()

internal fun Context.canImport(uri: Uri): Boolean {
    val authority = uri.authority ?: return false
    if (uri.scheme != "content" || authority.isBlank() || '@' in authority || authority == "$packageName.capture") return false
    return checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
        PackageManager.PERMISSION_GRANTED
}

// Keep the confirmed bytes, not a pointer a sharing app could replace after preview.
// A bounded list of blocks also supports unseekable pipes without trusting SIZE.
private class FileSnapshot(val name: String, val type: String) {
    val blocks = mutableListOf<ByteArray>()
    var size = 0
        private set

    suspend fun read(stream: InputStream, remaining: Int) {
        val limit = minOf(remaining, MAX_FILE_BYTES)
        while (size < limit) {
            val block = ByteArray(minOf(BLOCK_SIZE, limit - size))
            var offset = 0
            while (offset < block.size) {
                currentCoroutineContext().ensureActive()
                val n = stream.read(block, offset, block.size - offset)
                if (n < 0) break
                offset += n
            }
            if (offset > 0) blocks.add(block)
            size += offset
            if (offset < block.size) return
        }
        if (stream.read() >= 0) throw FileLimitException()
    }

    private fun stream() = SequenceInputStream(Collections.enumeration(blocks.mapIndexed { index, bytes ->
        ByteArrayInputStream(bytes, 0, minOf(bytes.size, size - index * BLOCK_SIZE))
    }))

    fun preview(maxSide: Int): Bitmap? {
        if (!type.startsWith("image/")) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
        stream().use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > maxSide) {
            options.inSampleSize *= 2
        }
        return stream().use { BitmapFactory.decodeStream(it, null, options) }
    }
}

private class FileLimitException : IOException()

internal class DraftAttachment private constructor(private val uri: Uri?, private val capture: File?) {
    constructor(uri: Uri) : this(uri, null)
    constructor(capture: File) : this(null, capture)

    private var snapshot by mutableStateOf<FileSnapshot?>(null)
    var name by mutableStateOf(if (capture != null) "photo.jpg" else null)
        private set
    val size get() = snapshot?.size ?: 0
    val ready get() = snapshot != null
    var thumbnail by mutableStateOf<Bitmap?>(null)
        private set
    var issue by mutableStateOf<ChatIssue?>(null)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    var uploadedId by mutableStateOf<String?>(null)
        private set

    fun dispose() {
        capture?.delete()
        snapshot = null
        thumbnail = null
    }

    fun retryRead() {
        if (!ready) issue = null
    }

    suspend fun preview() = withContext(Dispatchers.Default) { snapshot?.preview(1440) }

    private suspend fun load(context: Context, remaining: Int): FileSnapshot {
        if (capture != null) {
            val result = FileSnapshot("photo.jpg", "image/jpeg")
            capture.inputStream().use { result.read(it, remaining) }
            return result
        }
        val source = requireNotNull(uri)
        if (!context.canImport(source)) throw SecurityException()
        val resolver = context.contentResolver
        val name = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
        }?.take(255)?.replace(unsafeName, "_")?.trim()?.takeUnless { it.isBlank() || it == "." || it == ".." }
        val type = resolver.getType(source)?.takeIf { it.length <= 127 && mimePattern.matches(it) }
            ?: "application/octet-stream"
        this.name = name
        val result = FileSnapshot(name ?: "attachment", type)
        val descriptor = resolver.openAssetFileDescriptor(source, "r") ?: throw IOException()
        descriptor.use {
            if (Os.fstat(it.fileDescriptor).st_uid == Process.myUid()) throw SecurityException()
            it.createInputStream().use { input -> result.read(input, remaining) }
        }
        return result
    }

    suspend fun prepare(context: Context, remaining: Int) {
        try {
            val (file, preview) = withContext(Dispatchers.IO) {
                val file = load(context, remaining)
                if (file.size == 0) throw IOException()
                file to file.preview(180)
            }
            thumbnail = preview
            snapshot = file
            capture?.delete()
        } catch (_: FileLimitException) {
            issue = ChatIssue(R.string.att_limits)
        } catch (_: IOException) {
            issue = ChatIssue(R.string.att_read_failed)
        } catch (_: android.system.ErrnoException) {
            issue = ChatIssue(R.string.att_read_failed)
        } catch (_: RuntimeException) {
            // Providers may throw arbitrary IPC exceptions; do not expose their messages.
            currentCoroutineContext().ensureActive()
            issue = ChatIssue(R.string.att_read_failed)
        }
    }

    suspend fun upload(api: ChatApi, thread: String): String? {
        uploadedId?.let { return it }
        val file = snapshot ?: return null
        progress = 0f
        issue = null
        try {
            chatRequest({ issue = it }) {
                uploadedId = withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext()
                    val path = "/api/threads/${Uri.encode(thread)}/attachments?name=${Uri.encode(file.name)}"
                    api.connection(path, "POST", "application/json", write = { connection ->
                        connection.doOutput = true
                        connection.setFixedLengthStreamingMode(file.size)
                        connection.setRequestProperty("Content-Type", file.type)
                        connection.outputStream.use { output ->
                            var sent = 0
                            for (block in file.blocks) {
                                job.ensureActive()
                                val count = minOf(file.size - sent, block.size)
                                output.write(block, 0, count)
                                sent += count
                                progress = sent.toFloat() / file.size
                            }
                        }
                    }) { connection ->
                        val response = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                        response.getString("attachment_id").takeIf { it.length in 1..100 && it.isNotBlank() }
                            ?: throw JSONException("Invalid attachment ID")
                    }
                }
            }
            return uploadedId
        } finally {
            progress = null
        }
    }
}
