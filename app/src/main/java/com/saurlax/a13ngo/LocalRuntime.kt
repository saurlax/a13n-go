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
        LAUNCHING(R.string.launching, 64),
        CONNECTING(R.string.connecting, 82),
        OPENING(R.string.opening, 94),
    }

    private val root = File(context.noBackupFilesDir, "debian")
    private val home = File(context.noBackupFilesDir, "home")
    @Volatile private var stopped = false
    @Volatile private var process: Process? = null

    internal val installer = RuntimeInstaller(context, ::withGuestDevices)
    private val mobile = MobileModule(context)

    fun onScreenPermission(code: Int, result: Int, data: android.content.Intent?) =
        mobile.voice.onScreenPermission(code, result, data)

    fun onMobilePermission(code: Int) = mobile.onPermission(code)

    fun stop() {
        stopped = true
        installer.cancel()
        mobile.shutdown()
        process?.outputStream?.close()
    }

    private fun assetStamp(): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val version = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        return "$version:${info.lastUpdateTime}"
    }

    private fun prepare() {
        home.mkdirs()
        val plugin = File(home, ".a13n-harness-ui/app-plugins/a13n-go")
        val module = File(root, "python/lib/python3.13/site-packages/a13n_go")
        val stampFile = File(root, ".assets-stamp")
        val currentStamp = assetStamp()
        val assetsReady = stampFile.isFile && stampFile.readText() == currentStamp &&
            File(root, "start.py").isFile &&
            File(plugin, "app.toml").isFile &&
            File(plugin, "web/index.js").isFile &&
            File(module, "__init__.py").isFile
        if (!assetsReady) {
            File(plugin, "web").mkdirs()
            module.mkdirs()
            for (name in listOf("__init__.py", "bridge.py", "drawing.py", "history.py", "live_mobile.py", "session.py", "app.toml", "web/index.js")) {
                val dest = File(if (name == "app.toml" || name.startsWith("web/")) plugin else module, name)
                context.assets.open("a13n_go/$name").use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                }
            }
            context.assets.open("start.py").use { input ->
                File(root, "start.py").outputStream().use { input.copyTo(it) }
            }
            stampFile.writeText(currentStamp)
        }
        val network = context.getSystemService(ConnectivityManager::class.java)
        val servers = network.getLinkProperties(network.activeNetwork)?.dnsServers.orEmpty()
        val dnsText = servers.joinToString("") { "nameserver ${it.hostAddress}\n" }
        val resolv = File(root, "etc/resolv.conf")
        if (!resolv.isFile || resolv.readText() != dnsText) {
            resolv.writeText(dnsText)
        }
    }

    fun run(progress: (Stage) -> Unit, ready: (String) -> Unit) {
        if (stopped) return
        prepare()
        if (stopped) return
        withGuestDevices { dev -> launch(dev, progress, ready) }
    }

    private fun withGuestDevices(action: (File) -> Unit) {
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
            action(dev)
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
            put("PYTHONUTF8", "1")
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
                            status.connectTimeout = 2000
                            status.readTimeout = 10000
                            status.setRequestProperty("Authorization", "Bearer $key")
                            if (status.responseCode != 200) throw IOException("HUI status: ${status.responseCode}")
                        } finally {
                            status.disconnect()
                        }
                        serving = true
                        progress(Stage.OPENING)
                        ready("$origin/#api_key=$key")
                    } else when {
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

    companion object {
        internal fun isInstalled(context: android.content.Context, plan: RuntimePlan): Boolean {
            val marker = File(context.noBackupFilesDir, "debian/.runtime-id")
            return marker.isFile && runCatching { marker.readText() == plan.id }.getOrDefault(false)
        }
    }
}
