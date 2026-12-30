package com.saurlax.a13ngo.desktop

import com.saurlax.a13ngo.hui.HuiClient
import com.saurlax.a13ngo.hui.HuiEndpoint
import java.io.IOException
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class DesktopRuntime(
    private val profile: Path = defaultProfile(),
) : AutoCloseable {
    @Volatile private var process: Process? = null

    val profilePath: Path get() = profile

    fun start(): HuiEndpoint {
        check(process == null) { "Desktop runtime is already running." }
        profile.createDirectories()
        val config = profile.resolve("a13n-harness-ui.yaml")
        if (!config.exists() || config.readText() in listOf("{}\n", "{}\r\n")) {
            config.writeText("browser:\n  mode: disabled\n")
        }

        val port = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val key = randomKey()
        val command = huiCommand(port, config)
        val child = ProcessBuilder(command)
            .directory(profile.toFile())
            .redirectErrorStream(true)
            .apply {
                environment().putAll(
                    mapOf(
                        "A13N_HARNESS_UI_API_KEY" to key,
                        "COLUMNS" to "200",
                        "PYTHONIOENCODING" to "utf-8",
                    ),
                )
            }
            .start()
        process = child
        val output = StringBuilder()
        val reader = thread(name = "a13n-go-hui-output", isDaemon = true) {
            try {
                child.inputStream.reader(StandardCharsets.UTF_8).use { stream ->
                    val buffer = CharArray(2048)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        synchronized(output) {
                            output.append(buffer, 0, count)
                            if (output.length > 4000) output.delete(0, output.length - 4000)
                        }
                    }
                }
            } catch (failure: IOException) {
                // Process.destroy closes the pipe during shutdown.
                if (child.isAlive && process === child) throw failure
            }
        }

        val endpoint = HuiEndpoint("http://127.0.0.1:$port", key)
        try {
            awaitReady(child, endpoint)
        } catch (failure: Throwable) {
            process = null
            child.destroyForcibly()
            reader.join(1000)
            throw IOException("HUI failed to start.\n${synchronized(output) { output.toString() }}", failure)
        }
        return endpoint
    }

    override fun close() {
        val child = process ?: return
        process = null
        child.destroy()
        if (!child.waitFor(5, TimeUnit.SECONDS)) child.destroyForcibly()
    }

    private fun awaitReady(child: Process, endpoint: HuiEndpoint) {
        repeat(120) {
            if (!child.isAlive) error("HUI exited with code ${child.exitValue()}")
            try {
                if (HuiClient(endpoint).status() == 200) return
            } catch (_: IOException) {
                // The server can bind after its process starts; retry within the startup window.
            }
            Thread.sleep(250)
        }
        error("Timed out waiting for HUI at ${endpoint.origin}")
    }

    private fun huiCommand(port: Int, config: Path): List<String> {
        val configured = System.getenv("A13N_HUI_COMMAND")?.trim()?.takeIf { it.isNotEmpty() }
        val command = configured?.let(::splitCommand) ?: defaultHuiCommand()
        return command + listOf(
            "--config", config.toString(),
            "--data-root", profile.resolve("data").toString(),
            "--no-update-check", "webui",
            "--host", "127.0.0.1", "--port", port.toString(),
        )
    }

    private fun defaultHuiCommand(): List<String> {
        val python = System.getenv("A13N_HUI_PYTHON")?.trim()?.takeIf { it.isNotEmpty() } ?: "python3"
        return listOf(python, "-m", "a13n_harness_ui")
    }

    private fun splitCommand(command: String): List<String> = command
        .split(Regex("\\s+"))
        .filter(String::isNotEmpty)

    companion object {
        fun defaultProfile(): Path {
            val explicit = System.getenv("A13N_GO_PROFILE")?.trim()?.takeIf { it.isNotEmpty() }
            if (explicit != null) return Path.of(explicit).toAbsolutePath()
            val root = Path.of(System.getProperty("user.home"), ".a13n-go", "desktop")
            val identity = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize().toString()
            return root.resolve(sha256(identity).take(16))
        }

        private fun randomKey(): String = java.util.UUID.randomUUID().toString().replace("-", "")

        private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
