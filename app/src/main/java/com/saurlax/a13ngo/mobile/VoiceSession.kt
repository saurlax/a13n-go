package com.saurlax.a13ngo.mobile

import android.annotation.SuppressLint
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.net.LocalSocket
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.*
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.json.JSONObject

internal class VoiceSession(
    val run: String, private val peer: LocalSocket, private val inputRate: Int,
    private val outputRate: Int, private val ready: (VoiceSession) -> Unit, private val finish: () -> Unit,
) {
    val id = UUID.randomUUID().toString()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private enum class Mic(val code: Int) { MUTED(-1), LISTENING(-2), PAUSED(-3) }
    @Volatile private var mic = Mic.LISTENING
    private var beforePause = Mic.LISTENING
    val muted get() = mic != Mic.LISTENING
    val paused get() = mic == Mic.PAUSED
    enum class Work { IDLE, THINKING, ACTING }
    var work = Work.IDLE
        private set
    var toolFailed = false
        private set
    var lastAction = ""
        private set
    var setPaused: ((Boolean) -> Unit)? = null
    var update: (() -> Unit)? = null
    var onOverlayUpdate: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    @Volatile private var player: AudioTrack? = null
    private val playback = LinkedBlockingQueue<ByteArray>()
    private val pendingBytes = AtomicInteger()
    private val sinkLock = Any()
    @Volatile private var sink: DataOutputStream? = null
    var recording = false
        private set
    var screen: ScreenCapture? = null
    var canShowReply: (() -> Boolean)? = null
    var reply = ""
        private set
    private val expireReply = Runnable {
        reply = ""
        notifyUpdate()
    }

    private fun notifyUpdate() {
        update?.invoke()
        onOverlayUpdate?.invoke()
    }

    private fun progress(next: Work, failed: Boolean?, reply: String, action: String) {
        if (closed || paused) return
        val warning = failed ?: (next != Work.ACTING && toolFailed)
        main.removeCallbacks(expireReply)
        if (reply.isNotEmpty()) main.postDelayed(expireReply, 8_000)
        val nextAction = if (next == Work.ACTING && action.isNotEmpty()) action else if (next == Work.IDLE) "" else lastAction
        if (next != work || warning != toolFailed || this.reply != reply || nextAction != lastAction) {
            this.reply = reply
            work = next
            toolFailed = warning
            lastAction = nextAction
            notifyUpdate()
        }
    }

    private fun setInput(state: Mic) {
        if (closed || mic == state) return
        mic = state
        notifyUpdate()
    }

    private fun toggle() {
        if (mic != Mic.PAUSED) setInput(if (muted) Mic.LISTENING else Mic.MUTED)
    }

    fun toggleMute() = toggle()

    fun setMicListening(listening: Boolean) {
        if (closed) return
        if (paused) setPaused?.invoke(false)
        setInput(if (listening) Mic.LISTENING else Mic.MUTED)
    }

    fun sendCommandText(text: String) {
        val clean = text.trim()
        if (closed || clean.isEmpty()) return
        if (paused) setPaused?.invoke(false)
        thread(name = "Live command") {
            try {
                val payload = JSONObject().put("text", clean).toString().toByteArray(Charsets.UTF_8)
                val out = sink ?: return@thread
                synchronized(sinkLock) {
                    if (closed) return@synchronized
                    out.writeInt(-5)
                    out.writeInt(payload.size)
                    out.write(payload)
                    out.flush()
                }
            } catch (_: IOException) {
                // Socket shutdown is handled by the reader thread.
            }
        }
    }

    fun pauseInput() {
        work = Work.IDLE
        lastAction = ""
        main.removeCallbacks(expireReply)
        reply = ""
        beforePause = mic
        setInput(Mic.PAUSED)
    }

    fun resumeInput() = setInput(beforePause)

    fun stop() {
        if (closed) return
        closed = true
        sink = null
        main.removeCallbacksAndMessages(null)
        if (VoiceService.pending === this) VoiceService.pending = null
        try {
            peer.shutdownInput()
            peer.shutdownOutput()
        } catch (_: IOException) {
            // The Python peer may already have disconnected.
        } finally {
            peer.close()
        }
        screen?.close()
        screen = null
        onStop?.invoke()
        finish()
    }

    private fun worker(name: String, work: () -> Unit) {
        thread(name = name) {
            try {
                work()
            } catch (e: Exception) {
                if (!closed && e !is EOFException) Log.w("A13nGo", "$name ended", e)
            } finally {
                main.post { stop() }
            }
        }
    }

    fun watch() {
        worker("Live controls") {
            val source = DataInputStream(peer.inputStream)
            val buffer = ByteArray(8192)
            while (!closed) {
                val size = source.readInt()
                if (size == Int.MIN_VALUE) {
                    main.post { if (!closed && screen != null && !recording) start() }
                    continue
                }
                if (size == 0) {
                    main.post { toggle() }
                    continue
                }
                if (size < 0) {
                    require(size in -buffer.size..-2 && size % 2 == 0 && outputRate > 0)
                    source.readFully(buffer, 0, -size)
                    if (!muted && player != null) {
                        // Keep the controls reader free while AudioTrack waits for space.
                        if (pendingBytes.addAndGet(-size) > outputRate * 2 * 30) {
                            throw IOException("Live playback backlog exceeded 30 seconds")
                        }
                        playback.add(buffer.copyOf(-size))
                    }
                    continue
                }
                // The local runtime sends whole replies. Audio still uses the fixed PCM buffer.
                val message = if (size <= buffer.size) buffer else ByteArray(size)
                source.readFully(message, 0, size)
                val event = JSONObject(message.decodeToString(0, size))
                val next = Work.valueOf(event.getString("state").uppercase())
                val failed = if (event.has("failed")) event.getBoolean("failed") else null
                val reply = event.optString("reply")
                val action = event.optString("action")
                main.post { progress(next, failed, reply, action) }
            }
        }
    }

    private fun format(rate: Int, channels: Int) = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(channels).build()

    private fun buildPlayer(): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(format(outputRate, AudioFormat.CHANNEL_OUT_MONO))
        .apply {
            if (Build.VERSION.SDK_INT >= 31) {
                val minimum = AudioTrack.getMinBufferSize(
                    outputRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
                setBufferSizeInBytes(maxOf(minimum, outputRate * 2 / 5))
            }
        }
        .build().apply {
            if (Build.VERSION.SDK_INT >= 31) {
                setStartThresholdInFrames(minOf(bufferSizeInFrames, outputRate * 80 / 1000))
            }
        }

    private fun play(track: AudioTrack) {
        try {
            track.play()
            while (!closed) {
                val pcm = playback.take()
                if (pcm.isEmpty() || closed) return
                if (!muted) {
                    val written = track.write(pcm, 0, pcm.size)
                    if (written != pcm.size) throw IOException("Live playback wrote $written of ${pcm.size} bytes")
                }
                pendingBytes.addAndGet(-pcm.size)
            }
        } finally {
            player = null
            track.release()
        }
    }

    fun authorized() {
        try {
            DataOutputStream(peer.outputStream).writeInt(-4)
        } catch (_: IOException) {
            stop()
        }
    }

    @SuppressLint("MissingPermission") // VoiceController checks RECORD_AUDIO before starting the service.
    private fun start() {
        recording = true
        worker("Live microphone") {
            val recorder = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(format(inputRate, AudioFormat.CHANNEL_IN_MONO))
                .setBufferSizeInBytes(maxOf(inputRate / 5, AudioRecord.getMinBufferSize(inputRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))).build()
            var echo: AcousticEchoCanceler? = null
            try {
                if (outputRate > 0) {
                    if (AcousticEchoCanceler.isAvailable()) {
                        echo = AcousticEchoCanceler.create(recorder.audioSessionId)
                        echo?.enabled = true
                    }
                    val track = buildPlayer()
                    player = track
                    worker("Live playback") { play(track) }
                }
                val out = DataOutputStream(BufferedOutputStream(peer.outputStream))
                sink = out
                val pcm = ByteArray(inputRate / 50 * 2)
                var last: Mic? = null
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                main.post { if (!closed) ready(this) }
                while (!closed) {
                    val wasMuted = muted
                    val n = recorder.read(pcm, 0, pcm.size)
                    if (n <= 0 || closed) break
                    val state = mic
                    synchronized(sinkLock) {
                        if (closed) break
                        if (last != state) {
                            out.writeInt(state.code)
                            last = state
                        }
                        if (state != Mic.LISTENING || wasMuted) pcm.fill(0)
                        out.writeInt(n)
                        out.write(pcm, 0, n)
                        out.flush()
                    }
                }
            } finally {
                sink = null
                echo?.release()
                recorder.release()
                if (outputRate > 0) playback.add(ByteArray(0))
            }
        }
    }
}
