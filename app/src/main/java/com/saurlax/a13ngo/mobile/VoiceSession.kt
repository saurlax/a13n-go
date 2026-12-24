package com.saurlax.a13ngo.mobile

import android.annotation.SuppressLint
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.net.LocalSocket
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.*
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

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
    var update: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    @Volatile private var player: AudioTrack? = null
    @Volatile private var speakerRoute = true
    private val playback = LinkedBlockingQueue<ByteArray>()
    private val pendingBytes = AtomicInteger()
    @Volatile private var queuedAudioFrames = 0L
    var recording = false
        private set
    var screen: ScreenCapture? = null
    var onReply: ((String) -> Unit)? = null

    private fun setInput(state: Mic) {
        if (closed || mic == state) return
        mic = state
        update?.invoke()
    }

    private fun toggle() {
        if (mic != Mic.PAUSED) setInput(if (muted) Mic.LISTENING else Mic.MUTED)
    }

    fun pauseInput() {
        beforePause = mic
        setInput(Mic.PAUSED)
    }

    fun resumeInput() = setInput(beforePause)

    fun stop() {
        if (closed) return
        closed = true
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
                require(size in 1..640)
                source.readFully(buffer, 0, size)
                val reply = buffer.decodeToString(0, size)
                main.post { if (!closed) onReply?.invoke(reply) }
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
            addOnRoutingChangedListener({ routing ->
                speakerRoute = when (routing.routedDevice?.type) {
                    null, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> true
                    else -> false
                }
            }, main)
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
                    queuedAudioFrames += written / 2
                }
                pendingBytes.addAndGet(-pcm.size)
            }
        } finally {
            player = null
            track.release()
        }
    }

    private fun speakerIsPlaying(): Boolean {
        val track = player ?: return false
        return speakerRoute && (pendingBytes.get() > 0 || Integer.toUnsignedLong(track.playbackHeadPosition) < queuedAudioFrames)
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
        update?.invoke()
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
                val sink = DataOutputStream(BufferedOutputStream(peer.outputStream))
                val pcm = ByteArray(inputRate / 50 * 2)
                var last: Mic? = null
                var echoTail = 0L
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                main.post { if (!closed) ready(this) }
                while (!closed) {
                    val wasMuted = muted
                    val speakerWasPlaying = speakerIsPlaying()
                    val n = recorder.read(pcm, 0, pcm.size)
                    if (n <= 0 || closed) break
                    val state = mic
                    if (last != state) {
                        sink.writeInt(state.code)
                        last = state
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (speakerWasPlaying || speakerIsPlaying()) echoTail = now + 160
                    // Keep the provider's input clock running while suppressing speaker feedback.
                    if (state != Mic.LISTENING || wasMuted || now < echoTail) pcm.fill(0)
                    sink.writeInt(n)
                    sink.write(pcm, 0, n)
                    sink.flush()
                }
            } finally {
                echo?.release()
                recorder.release()
                if (outputRate > 0) playback.add(ByteArray(0))
            }
        }
    }
}
