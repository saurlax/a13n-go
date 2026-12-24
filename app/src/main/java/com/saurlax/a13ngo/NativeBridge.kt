package com.saurlax.a13ngo

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.system.ErrnoException
import android.util.Log
import com.saurlax.a13ngo.mobile.MobileModule
import org.json.JSONException
import org.json.JSONObject
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.concurrent.thread

internal class NativeBridge(private val mobile: MobileModule) : Closeable {
    val name = "a13n-go-" + UUID.randomUUID()
    private val server = LocalServerSocket(name)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var started = false

    fun acceptFrom(pid: Int) {
        if (started) return
        started = true
        thread(name = "a13n-go-bridge") {
            while (!closed) {
                try {
                    val peer = server.accept()
                    var transferred = false
                    try {
                        val caller = peer.peerCredentials
                        if (caller.uid == Process.myUid() && caller.pid == pid) handle(peer) { request ->
                            peer.soTimeout = 0
                            transferred = main.post {
                                if (closed) peer.close() else mobile.voice.open(request, peer)
                            }
                        }
                    } finally {
                        if (!transferred) peer.close()
                    }
                } catch (error: IOException) {
                    if (!closed) Log.w("A13nGo", "Native connection closed", error)
                } catch (_: JSONException) {
                    Log.w("A13nGo", "Invalid native request")
                }
            }
        }
    }

    private fun handle(peer: LocalSocket, transfer: (JSONObject) -> Unit) {
        peer.soTimeout = 3000
        val input = DataInputStream(peer.inputStream)
        val size = input.readInt()
        if (size !in 1..16384) return
        val data = ByteArray(size)
        input.readFully(data)
        val request = JSONObject(String(data, Charsets.UTF_8))
        if (request.optString("module") == "voice") return transfer(request)
        val result = CompletableFuture<JSONObject>()
        try {
            // A result must wake the same poll that watches for client cancellation.
            // Closing the write end signals POLLHUP even when completion precedes poll.
            val (reader, writer) = Os.pipe()
            result.whenComplete { _, _ -> Os.close(writer) }
            try {
                val peerEvents = StructPollfd().apply {
                    fd = peer.fileDescriptor
                    events = OsConstants.POLLIN.toShort()
                }
                val ready = StructPollfd().apply { fd = reader }
                val watchers = arrayOf(peerEvents, ready)
                main.post {
                    if (!closed && !result.isDone) {
                        if (request.optString("module") == "live_mobile") mobile.handle(request, result)
                        else result.complete(JSONObject().put("error", "Unknown module"))
                    }
                }
                while (!result.isDone) {
                    if (closed) return
                    Os.poll(watchers, 100)
                    if (peerEvents.revents.toInt() != 0) return
                }
            } finally {
                Os.close(reader)
            }
            peer.outputStream.write("${result.get()}\n".toByteArray())
        } catch (error: ErrnoException) {
            throw IOException(error)
        } finally {
            if (result.cancel(false)) main.post { mobile.cancel(result) }
        }
    }

    override fun close() {
        closed = true
        main.post { mobile.shutdown() }
        if (started) Os.shutdown(server.fileDescriptor, OsConstants.SHUT_RDWR)
        server.close()
    }
}
