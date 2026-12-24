package com.saurlax.a13ngo

import android.os.Handler
import android.os.Looper
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.saurlax.a13ngo.mobile.VoiceService
import com.saurlax.a13ngo.mobile.VoiceSession
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONException
import org.json.JSONObject
import java.net.Proxy

internal enum class MobilePhase(@param:StringRes val label: Int) {
    Idle(R.string.live_start),
    Connecting(R.string.live_connecting),
    Permission(R.string.live_permission),
    Live(R.string.live_active),
    Closing(R.string.live_closing),
}

internal class NativeMobileSession(private val api: ChatApi) {
    var phase by mutableStateOf(MobilePhase.Idle)
        private set
    var reply by mutableStateOf("")
        private set
    var issue by mutableStateOf<Int?>(null)
        private set
    private val main = Handler(Looper.getMainLooper())
    private var socket: WebSocket? = null
    private var voice: VoiceSession? = null
    var paused by mutableStateOf(false)
        private set

    fun setControlPaused(value: Boolean) {
        voice?.setPaused?.invoke(value)
    }

    fun start(model: String, playback: Boolean, language: String) {
        if (socket != null) return
        issue = null
        phase = MobilePhase.Permission
        val startMessage = JSONObject().put("model", model).put("voice", true)
            .put("playback", playback).put("language", language).toString()
        socket = client.newWebSocket(api.mobileSocketRequest(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = dispatch(webSocket) {
                if (!webSocket.send(api.socketAuth()) || !webSocket.send(startMessage)) {
                    finish(R.string.live_connect_failed)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) = dispatch(webSocket) {
                if (phase == MobilePhase.Closing) return@dispatch
                val message = try {
                    JSONObject(text)
                } catch (_: JSONException) {
                    finish(R.string.chat_response_invalid)
                    return@dispatch
                }
                when (message.optString("type")) {
                    "connecting" -> {
                        // The local server sends this only after Android authorizes this session.
                        voice = VoiceService.pending
                        phase = MobilePhase.Connecting
                    }
                    "mic" -> {
                        paused = message.optBoolean("paused")
                        phase = MobilePhase.Live
                    }
                    "assistant" -> reply = message.optString("text")
                    "voice_unavailable" -> issue = R.string.live_voice_unavailable
                    "error" -> issue = R.string.live_provider_error
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dispatch(webSocket) {
                val error = when (code) {
                    1000 -> issue
                    4400 -> R.string.live_model_unsupported
                    4404 -> R.string.live_connection_timeout
                    4408 -> R.string.live_setup_timeout
                    4409 -> R.string.live_busy
                    else -> issue ?: R.string.live_disconnected
                }
                finish(if (phase == MobilePhase.Closing) null else error)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dispatch(webSocket) {
                finish(if (phase == MobilePhase.Closing) null else issue ?: R.string.live_connect_failed)
            }
        })
    }

    fun stop() {
        val active = socket ?: return
        if (phase == MobilePhase.Closing) return
        if (phase != MobilePhase.Live || !active.send(STOP)) {
            finish(null)
            return
        }
        phase = MobilePhase.Closing
        // Release local capture even if the server never processes the stop request.
        voice?.stop()
        main.postDelayed({ if (socket === active) finish(null) }, 5000L)
    }

    fun dispose() {
        finish(null)
    }

    private fun dispatch(sender: WebSocket, action: () -> Unit) {
        main.post { if (sender === socket) action() }
    }

    private fun finish(@StringRes error: Int?) {
        val active = socket
        socket = null
        phase = MobilePhase.Idle
        voice?.stop()
        voice = null
        paused = false
        reply = ""
        issue = error
        active?.cancel()
    }

    private companion object {
        const val STOP = """{"type":"stop"}"""
        val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).build()
    }
}
