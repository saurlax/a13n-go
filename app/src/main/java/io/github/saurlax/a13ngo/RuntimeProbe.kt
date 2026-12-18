package io.github.saurlax.a13ngo

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class RuntimeProbe(private val context: Context) {
    fun run(): String {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val root = File(context.filesDir, "rootfs")
        val guest = File(root, "bin/busybox")
        guest.parentFile!!.mkdirs()
        context.assets.open("busybox").use { input ->
            guest.outputStream().use { output -> input.copyTo(output) }
        }
        if (!guest.setExecutable(true, true)) throw IOException("Cannot set BusyBox permissions")

        val log = File(context.cacheDir, "probe.log")
        // A second absolute invocation forces the guest shell to launch a child.
        val command = "/bin/busybox uname -m && echo child-ok"
        val builder = ProcessBuilder(
            "$nativeDir/libproot.so", "-r", root.path, "-w", "/",
            "/bin/busybox", "sh", "-c", command,
        ).redirectErrorStream(true).redirectOutput(log)
        builder.environment().apply {
            clear()
            put("PROOT_LOADER", "$nativeDir/libproot-loader.so")
            put("PROOT_TMP_DIR", context.cacheDir.path)
            put("LD_LIBRARY_PATH", nativeDir)
            // The APK filename differs from the Termux SONAME libtalloc.so.2.
            put("LD_PRELOAD", "$nativeDir/libtalloc.so")
            put("PATH", "/bin")
        }
        val process = builder.start()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw IOException("PRoot timed out\n${log.readText()}")
        }
        val output = log.readText().trim()
        if (process.exitValue() != 0 || !output.endsWith("aarch64\nchild-ok")) {
            throw IOException("Unexpected PRoot result (exit ${process.exitValue()})\n$output")
        }
        return output
    }
}
