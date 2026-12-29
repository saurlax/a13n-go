package com.saurlax.a13ngo

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLongArray
import java.util.zip.ZipFile

internal data class Wheel(val name: String, val size: Long, val digest: String, val path: String) {
    val filename = path.substringAfterLast('/')
}

internal enum class PackageSource(val label: Int, val base: String) {
    Official(R.string.runtime_official, "https://files.pythonhosted.org/"),
    Tsinghua(R.string.runtime_tuna, "https://pypi.tuna.tsinghua.edu.cn/"),
    Aliyun(R.string.runtime_aliyun, "https://mirrors.aliyun.com/pypi/"),
    Tencent(R.string.runtime_tencent, "https://mirrors.cloud.tencent.com/pypi/"),
    Huawei(R.string.runtime_huawei, "https://repo.huaweicloud.com/repository/pypi/"),
    Custom(R.string.runtime_custom, ""),
}

internal class RuntimePlan(val id: String, val wheels: List<Wheel>, private val debug: Boolean) {
    val total = wheels.sumOf { it.size }
    fun directory(value: String): HttpUrl? {
        val url = value.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps && !(debug && url.host == "127.0.0.1")) return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return null
        return if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
    }
}

internal fun Context.runtimePlan(): RuntimePlan {
    val base = assets.open("base-id").bufferedReader().use { it.readLine() }
    val index = assets.open("wheels.txt").use { it.readBytes() }
    val id = MessageDigest.getInstance("SHA-256").digest(index).joinToString("") { "%02x".format(it) }
    val wheels = index.inputStream().bufferedReader().readLines().map { line ->
        val (name, size, digest, path) = line.split(' ')
        Wheel(name, size.toLong(), digest, path)
    }
    return RuntimePlan("$base\n$id", wheels, applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
}

internal data class RuntimeProgress(
    val plan: RuntimePlan,
    val bytes: Long,
    val uvBytes: Long,
    val verified: Int = 0,
    val current: String? = null,
    val installing: Int? = null,
    val error: String? = null,
)

internal class RuntimeInstaller(private val context: Context, private val withDevices: ((File) -> Unit) -> Unit) {
    private val base = context.noBackupFilesDir
    private val root = File(base, "debian")
    private val staging = File(base, "runtime-staging")
    private val previous = File(base, "runtime-previous")
    private val downloads = File(base, "runtime-downloads")
    @Volatile private var cancelled = false
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()
    @Volatile private var installProcess: Process? = null

    fun cancel() {
        cancelled = true
        activeCalls.forEach { it.cancel() }
        installProcess?.destroyForcibly()
    }

    private fun checkActive() {
        if (cancelled) throw InterruptedIOException()
    }

    // Invoked on MainActivity's single runtime worker. No network until the user confirms.
    fun prepare(plan: RuntimePlan, source: HttpUrl?, report: (RuntimeProgress) -> Unit): Boolean {
        // Recover a process death between the two directory renames.
        if (!root.exists() && previous.exists()) Files.move(previous.toPath(), root.toPath(), ATOMIC_MOVE)
        if (previous.exists()) removeTree(previous)
        if (staging.exists()) removeTree(staging)
        val marker = File(root, ".runtime-id")
        if (marker.isFile && marker.readText() == plan.id) {
            if (downloads.exists()) removeTree(downloads)
            return true
        }
        val sizes = LongArray(plan.wheels.size) { index ->
            val wheel = plan.wheels[index]
            file(wheel).length().coerceAtMost(wheel.size)
        }
        var status = RuntimeProgress(plan, sizes.sum(), sizes.first())
        if (source == null) {
            report(status)
            return false
        }
        var lastFailedWheel: String? = null
        try {
            Files.createDirectories(downloads.toPath())
            val filenames = plan.wheels.mapTo(mutableSetOf()) { it.filename }
            downloads.listFiles()?.filter { it.name !in filenames }?.forEach { Files.delete(it.toPath()) }

            val perWheelBytes = AtomicLongArray(plan.wheels.size)
            for (i in sizes.indices) perWheelBytes.set(i, sizes[i])
            val verifiedCount = AtomicInteger(0)
            val reportLock = Any()
            var lastReportedMs = 0L

            fun totalReceived(): Long {
                var sum = 0L
                for (i in 0 until perWheelBytes.length()) sum += perWheelBytes.get(i)
                return sum
            }

            fun emitProgress(currentName: String?, force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                synchronized(reportLock) {
                    if (!force && now - lastReportedMs < 120) return
                    lastReportedMs = now
                    status = status.copy(
                        bytes = totalReceived(),
                        uvBytes = perWheelBytes.get(0),
                        verified = verifiedCount.get(),
                        current = currentName ?: status.current,
                    )
                    report(status)
                }
            }

            val workers = 4
            val pool = Executors.newFixedThreadPool(workers)
            try {
                val completion = ExecutorCompletionService<Unit>(pool)
                for ((index, wheel) in plan.wheels.withIndex()) {
                    completion.submit {
                        checkActive()
                        val target = file(wheel)
                        if (target.length() > wheel.size) Files.delete(target.toPath())
                        fun updateBytes(bytes: Long, force: Boolean = false) {
                            perWheelBytes.set(index, bytes)
                            emitProgress(wheel.name, force = force)
                        }
                        try {
                            var inlineDigest: String? = null
                            if (target.length() < wheel.size) {
                                updateBytes(target.length(), force = true)
                                val url = wheelUrl(source, wheel)
                                inlineDigest = transfer(url, wheel, target) { updateBytes(it) }
                            }
                            val ok = if (inlineDigest != null) inlineDigest == wheel.digest else verified(target, wheel)
                            if (!ok) {
                                Files.deleteIfExists(target.toPath())
                                updateBytes(0, force = true)
                                throw IOException(context.getString(R.string.runtime_mismatch))
                            }
                            verifiedCount.incrementAndGet()
                            emitProgress(wheel.name, force = true)
                        } catch (e: IOException) {
                            lastFailedWheel = wheel.name
                            throw e
                        }
                    }
                }
                for (i in plan.wheels.indices) {
                    checkActive()
                    try {
                        completion.take().get()
                    } catch (e: ExecutionException) {
                        throw (e.cause as? IOException) ?: IOException(e.cause?.message ?: context.getString(R.string.local_failed))
                    }
                }
            } finally {
                activeCalls.forEach { it.cancel() }
                pool.shutdownNow()
            }

            Files.createDirectory(staging.toPath())
            fun installing(label: Int) {
                checkActive()
                status = status.copy(current = null, installing = label)
                report(status)
            }
            // Android packages .tar.gz assets as .tar and transparently decompresses them.
            installing(R.string.runtime_debian)
            extract("rootfs.tar")
            installing(R.string.runtime_python)
            extract("python.tar")
            installing(R.string.runtime_uv)
            installUv(file(plan.wheels.first()))
            installing(R.string.runtime_libraries)
            withDevices { dev -> installPackages(dev, plan.wheels.drop(1)) }
            // Android denies tar's hard link for the versioned Perl alias.
            Files.createSymbolicLink(File(staging, "usr/bin/perl5.40.1").toPath(), File("perl").toPath())
            File(staging, ".runtime-id").writeText(plan.id)
            checkActive()
            if (root.exists()) Files.move(root.toPath(), previous.toPath(), ATOMIC_MOVE)
            Files.move(staging.toPath(), root.toPath(), ATOMIC_MOVE)
            if (previous.exists()) removeTree(previous)
            removeTree(downloads)
            return true
        } catch (error: IOException) {
            if (!cancelled) {
                // The last throttled update can lag behind the file when a stream disconnects.
                val saved = plan.wheels.sumOf { file(it).length().coerceAtMost(it.size) }
                val wheelName = lastFailedWheel ?: status.current
                val message = if (wheelName != null && error is java.net.ProtocolException) {
                    context.getString(R.string.runtime_short, wheelName)
                } else listOfNotNull(wheelName, error.message ?: context.getString(R.string.local_failed)).joinToString(": ")
                report(status.copy(bytes = saved, uvBytes = file(plan.wheels.first()).length(), installing = null, error = message))
            }
            return false
        }
    }

    private fun file(wheel: Wheel) = File(downloads, wheel.filename)

    // Public mirrors mirror PyPI's packages/ layout. Custom sources use the Simple API,
    // so private repositories can choose their own wheel paths.
    private fun wheelUrl(source: HttpUrl, wheel: Wheel): HttpUrl {
        if (PackageSource.entries.any { it.base == source.toString() }) return requireNotNull(source.resolve(wheel.path))
        val index = source.newBuilder().addPathSegment(wheel.name).addPathSegment("").build()
        val call = client.newCall(Request.Builder().url(index).header("Accept", "text/html").build())
        activeCalls.add(call)
        try {
            checkActive()
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val input = response.body.source()
                while (!input.exhausted()) {
                    val end = input.indexOf('\n'.code.toByte(), 0, 4L * 1024 * 1024)
                    if (end == -1L && input.buffer.size >= 4L * 1024 * 1024) break
                    val line = input.readUtf8Line() ?: break
                    if (!line.contains(wheel.filename)) continue
                    for (match in link.findAll(line)) {
                        val url = response.request.url.resolve(match.groupValues[1].replace("&amp;", "&")) ?: continue
                        if (url.pathSegments.last() == wheel.filename && url.username.isEmpty() && url.password.isEmpty() &&
                            (url.isHttps || !source.isHttps && url.host == source.host)) return url
                    }
                }
                throw IOException(context.getString(R.string.runtime_missing))
            }
        } finally { activeCalls.remove(call) }
    }

    private fun transfer(url: HttpUrl, part: Wheel, target: File, progress: (Long) -> Unit): String? {
        val offset = target.length()
        val result = fetch(url, part, target, offset, progress)
        if (result == FetchResult.FallbackToFull) {
            // A mirror can reject a partial request even when it serves full files.
            // Keep the prefix until a valid full response is ready to replace it.
            checkActive()
            val full = fetch(url, part, target, 0, progress)
            return (full as? FetchResult.Completed)?.digest
        }
        return (result as? FetchResult.Completed)?.digest
    }

    private sealed interface FetchResult {
        data object FallbackToFull : FetchResult
        data class Completed(val digest: String?) : FetchResult
    }

    private fun fetch(url: HttpUrl, part: Wheel, target: File, offset: Long, progress: (Long) -> Unit): FetchResult {
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val call = client.newCall(request.build())
        activeCalls.add(call)
        try {
            checkActive()
            call.execute().use { response ->
                if (offset > 0 && response.code == 416) return FetchResult.FallbackToFull
                val append = response.code == 206 && offset > 0
                if (response.code == 206 && response.header("Content-Range") != "bytes $offset-${part.size - 1}/${part.size}") {
                    if (offset > 0) return FetchResult.FallbackToFull
                    throw IOException(context.getString(R.string.runtime_range))
                }
                if (response.code != 206 && response.code != 200) throw IOException("HTTP ${response.code}")
                // A mirror that ignores Range sent a fresh 200. Never append it to a prefix.
                var received = if (append) offset else 0L
                val expected = part.size - received
                val length = response.body.contentLength()
                if (length != -1L && length != expected) throw IOException(context.getString(R.string.runtime_mismatch))
                val hash = if (!append) MessageDigest.getInstance("SHA-256") else null
                val input = response.body.byteStream()
                val buffer = ByteArray(65536)
                var last = 0L
                java.io.FileOutputStream(target, append).use { output ->
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count == -1) break
                        if (received + count > part.size) throw IOException(context.getString(R.string.runtime_mismatch))
                        output.write(buffer, 0, count)
                        hash?.update(buffer, 0, count)
                        received += count
                        val now = SystemClock.elapsedRealtime()
                        if (now - last >= 150 || received == part.size) {
                            progress(received)
                            last = now
                        }
                    }
                }
                if (received != part.size) throw java.net.ProtocolException()
                val digest = hash?.digest()?.joinToString("") { "%02x".format(it) }
                return FetchResult.Completed(digest)
            }
        } finally {
            activeCalls.remove(call)
        }
    }

    private fun verified(file: File, part: Wheel): Boolean {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                checkActive()
                val size = input.read(buffer)
                if (size == -1) break
                hash.update(buffer, 0, size)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) } == part.digest
    }

    private fun installUv(archive: File) {
        val uv = File(staging, "usr/local/bin/uv")
        ZipFile(archive).use { zip ->
            val binary = zip.entries().asSequence().single { it.name.endsWith(".data/scripts/uv") }
            zip.getInputStream(binary).use { input -> uv.outputStream().use { input.copyTo(it, 65536) } }
        }
        if (!uv.setExecutable(true)) throw IOException("Cannot set uv permissions")
    }

    private fun installPackages(dev: File, wheels: List<Wheel>) {
        val log = File(context.cacheDir, "uv-install.log")
        val command = listOf(
            File(context.applicationInfo.nativeLibraryDir, "libtawcroot.so").path, "-s", "-r", staging.path,
            "-b", "${dev.path}:/dev", "-b", "/proc:/proc", "-b", "${downloads.path}:/wheels", "--",
            "/usr/local/bin/uv", "--no-config", "--offline", "--no-cache", "pip", "install", "--no-index", "--no-deps",
            "--python", "/python/bin/python", "--target", "/python/lib/python3.13/site-packages", "--link-mode", "copy",
        ) + wheels.map { "/wheels/${it.filename}" }
        Files.createDirectory(File(staging, "wheels").toPath())
        val concurrency = Runtime.getRuntime().availableProcessors().coerceIn(2, 6).toString()
        val builder = ProcessBuilder(command).directory(staging).redirectErrorStream(true).redirectOutput(log)
        builder.environment().apply {
            clear()
            put("HOME", "/root")
            put("PATH", "/python/bin:/usr/local/bin:/usr/bin:/bin")
            put("UV_CONCURRENT_INSTALLS", concurrency)
            put("UV_CONCURRENT_DOWNLOADS", concurrency)
            put("RAYON_NUM_THREADS", concurrency)
        }
        runInstaller(builder) { child ->
            if (child.waitFor() != 0) throw IOException(log.readText().takeLast(1200))
        }
        Files.delete(File(staging, "wheels").toPath())
    }

    private fun extract(name: String) {
        val log = File(context.cacheDir, "tar.log")
        val builder = ProcessBuilder("/system/bin/tar", "-xo", "--exclude=usr/bin/perl5.40.1", "-C", staging.path)
            .redirectErrorStream(true).redirectOutput(log)
        runInstaller(builder) { tar ->
            context.assets.open(name).use { input ->
                tar.outputStream.use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        checkActive()
                        val size = input.read(buffer)
                        if (size == -1) break
                        output.write(buffer, 0, size)
                    }
                }
            }
            if (tar.waitFor() != 0) throw IOException("Extracting $name: ${log.readText()}")
        }
    }

    private fun runInstaller(builder: ProcessBuilder, run: (Process) -> Unit) {
        checkActive()
        val child = builder.start()
        installProcess = child
        try {
            checkActive()
            run(child)
        } finally {
            if (child.isAlive) {
                child.destroyForcibly()
                child.waitFor()
            }
            installProcess = null
        }
    }

    private fun removeTree(directory: File) {
        // Debian contains absolute symlinks; never follow them during cleanup.
        Files.walk(directory.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        }
    }

    private companion object {
        val link = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val client by lazy {
            OkHttpClient.Builder()
                .dispatcher(Dispatcher().apply {
                    maxRequests = 16
                    maxRequestsPerHost = 6
                })
                .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
                .followSslRedirects(false)
                .addInterceptor { chain ->
                    // Identify the installer to mirrors rather than sending the generic HTTP client name.
                    val request = chain.request().newBuilder()
                        .header("User-Agent", "a13n-Go (Android; package installer; +https://github.com/saurlax/a13n-go)")
                        .build()
                    chain.proceed(request)
                }
                .build()
        }
    }
}
