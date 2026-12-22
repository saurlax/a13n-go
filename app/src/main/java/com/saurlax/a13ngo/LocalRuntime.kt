package com.saurlax.a13ngo

import android.app.Activity
import android.net.ConnectivityManager
import com.saurlax.a13ngo.mobile.MobileModule
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files
import java.util.UUID

class LocalRuntime(private val context: Activity) {
    enum class Stage(val label: Int, val progress: Int) {
        PREPARING(R.string.starting, 8),
        CHECKING(R.string.checking, 24),
        DOWNLOADING(R.string.downloading, 36),
        INSTALLING(R.string.installing, 48),
        LAUNCHING(R.string.launching, 64),
        CONNECTING(R.string.connecting, 82),
        OPENING(R.string.opening, 94),
    }

    private val root = File(context.noBackupFilesDir, "debian")
    private val home = File(context.noBackupFilesDir, "home")
    @Volatile private var stopped = false
    @Volatile private var process: Process? = null

    private val mobile = MobileModule(context)

    fun onScreenPermission(code: Int, result: Int, data: android.content.Intent?) =
        mobile.voice.onScreenPermission(code, result, data)

    fun onVoicePermission(code: Int) = mobile.voice.onPermission(code)

    fun stop() {
        stopped = true
        mobile.shutdown()
        process?.outputStream?.close()
    }

    private fun prepare() {
        val id = context.assets.open("runtime-id").bufferedReader().use { it.readText().trim() }
        val marker = File(root, ".runtime-id")
        if (!marker.exists() || marker.readText() != id) {
            // Debian contains absolute symlinks. Never follow them during cleanup.
            if (root.exists()) Files.walk(root.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
            }
            if (!root.mkdirs()) throw IOException("Cannot create runtime")
            for (asset in listOf("rootfs.tar", "python.tar")) {
                val log = File(context.cacheDir, "tar.log")
                val tar = ProcessBuilder("/system/bin/tar", "-xo", "--exclude=usr/bin/perl5.40.1", "-C", root.path)
                    .redirectErrorStream(true).redirectOutput(log).start()
                context.assets.open(asset).use { input ->
                    tar.outputStream.use { input.copyTo(it) }
                }
                if (tar.waitFor() != 0) throw IOException("Extracting $asset: ${log.readText()}")
            }
            // Android denies tar's hard link for the versioned Perl alias.
            Files.createSymbolicLink(File(root, "usr/bin/perl5.40.1").toPath(), File("perl").toPath())
            val uv = File(root, "usr/local/bin/uv")
            context.assets.open("uv").use { input -> uv.outputStream().use { input.copyTo(it) } }
            if (!uv.setExecutable(true)) throw IOException("Cannot set uv permissions")
            marker.writeText(id)
        }
        home.mkdirs()
        val plugin = File(home, ".a13n-harness-ui/app-plugins/a13n-go")
        val module = File(root, "python/lib/python3.13/site-packages/a13n_go")
        File(plugin, "web").mkdirs()
        module.mkdirs()
        for (name in listOf("__init__.py", "bridge.py", "live_mobile.py", "session.py", "app.toml", "web/index.js")) {
            val dest = File(if (name == "app.toml" || name.startsWith("web/")) plugin else module, name)
            context.assets.open("a13n_go/$name").use { input ->
                dest.outputStream().use { input.copyTo(it) }
            }
        }
        val network = context.getSystemService(ConnectivityManager::class.java)
        val servers = network.getLinkProperties(network.activeNetwork)?.dnsServers.orEmpty()
        File(root, "etc/resolv.conf").writeText(servers.joinToString("") { "nameserver ${it.hostAddress}\n" })
        context.assets.open("start.py").use { input ->
            File(root, "start.py").outputStream().use { input.copyTo(it) }
        }
    }

    fun run(progress: (Stage) -> Unit, ready: (String) -> Unit) {
        prepare()
        progress(Stage.CHECKING)
        if (stopped) return
        val dev = Files.createTempDirectory(context.cacheDir.toPath(), "tawcroot-dev-").toFile()
        try {
            // tawcroot binds directories. Expose Android's device nodes through a guest /dev view.
            for (name in listOf("null", "zero", "full", "urandom", "tty", "ptmx", "pts")) {
                val device = File("/dev", name)
                if (device.exists()) Files.createSymbolicLink(File(dev, name).toPath(), device.toPath())
            }
            for ((name, target) in mapOf(
                "random" to "/dev/urandom", "fd" to "/proc/self/fd",
                "stdin" to "/proc/self/fd/0", "stdout" to "/proc/self/fd/1", "stderr" to "/proc/self/fd/2",
            )) {
                Files.createSymbolicLink(File(dev, name).toPath(), File(target).toPath())
            }
            launch(dev, progress, ready)
        } finally {
            dev.listFiles()?.forEach { it.delete() }
            dev.delete()
        }
    }

    private fun launch(dev: File, progress: (Stage) -> Unit, ready: (String) -> Unit) {
        val launcher = File(context.applicationInfo.nativeLibraryDir, "libtawcroot.so")
        val key = UUID.randomUUID().toString()
        val port = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val origin = "http://127.0.0.1:$port"
        val builder = ProcessBuilder(
            launcher.path, "-s", "-r", root.path,
            "-b", "${dev.path}:/dev", "-b", "/proc:/proc", "-b", "${home.path}:/root",
            "--", "/python/bin/python", "-u", "/start.py",
        ).directory(File(root, "root")).redirectErrorStream(true)
        builder.environment().apply {
            clear()
            put("PATH", "/python/bin:/usr/local/bin:/usr/bin:/bin")
            put("HOME", "/root")
            put("HUI_PORT", port.toString())
            put("LANG", "C.UTF-8")
        }
        if (stopped) return
        NativeBridge(mobile).use { bridge ->
            builder.environment()["A13N_GO_SOCKET"] = bridge.name
            serve(builder, bridge, origin, key, progress, ready)
        }
    }

    private fun serve(
        builder: ProcessBuilder, bridge: NativeBridge, origin: String, key: String,
        progress: (Stage) -> Unit, ready: (String) -> Unit,
    ) {
        val child = builder.start()
        val recent = ArrayDeque<String>()
        try {
            child.outputStream.write("$key\n".toByteArray())
            child.outputStream.flush()
            process = child
            if (stopped) return
            var serving = false
            child.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (stopped) continue
                    if (serving) continue
                    if (line.startsWith("A13N_GO_PID=")) {
                        bridge.acceptFrom(line.substringAfter('=').toInt())
                        continue
                    }
                    val safe = line.replace(key, "[redacted]")
                    recent.addLast(safe)
                    if (recent.size > 18) recent.removeFirst()
                    if ("WebUI ready." in line) {
                        progress(Stage.CONNECTING)
                        val status = URL("$origin/api/status").openConnection() as HttpURLConnection
                        try {
                            status.instanceFollowRedirects = false
                            status.connectTimeout = 5000
                            status.readTimeout = 15000
                            status.setRequestProperty("Authorization", "Bearer $key")
                            if (status.responseCode != 200) throw IOException("HUI status: ${status.responseCode}")
                        } finally {
                            status.disconnect()
                        }
                        serving = true
                        progress(Stage.OPENING)
                        ready("$origin/#api_key=$key")
                    } else when {
                        safe.startsWith("Resolved ") || safe.startsWith("Downloading ") ->
                            progress(Stage.DOWNLOADING)
                        safe.startsWith("Prepared ") -> progress(Stage.INSTALLING)
                        safe.startsWith("Starting Harness UI") -> progress(Stage.LAUNCHING)
                    }
                }
            }
            if (!stopped) throw IOException("tawcroot exited (${child.waitFor()})\n" + recent.joinToString("\n"))
        } finally {
            process = null
            child.outputStream.close()
            child.waitFor()
        }
    }
}
