package com.saurlax.a13ngo.mobile

import android.annotation.SuppressLint
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.*
import java.util.UUID
import kotlin.concurrent.thread

internal class VoiceSession(
    val run: String, private val peer: LocalSocket, private val inputRate: Int,
    private val outputRate: Int, private val finish: () -> Unit,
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

    // Expiry removes the capsule. Only an explicit unmute in Go can reopen input.
    fun endPauseMuted() = setInput(Mic.MUTED)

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
        main.postDelayed({ stop() }, 180_000)
        worker("Live playback") {
            val source = DataInputStream(peer.inputStream)
            val buffer = ByteArray(8192)
            while (!closed) {
                val size = source.readInt()
                if (size == 0) {
                    main.post { toggle() }
                    continue
                }
                require(size in 2..buffer.size && size % 2 == 0)
                source.readFully(buffer, 0, size)
                val track = checkNotNull(player)
                if (track.write(buffer, 0, size) != size) break
            }
        }
    }

    private fun format(rate: Int, channels: Int) = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(channels).build()

    @SuppressLint("MissingPermission") // VoiceController checks RECORD_AUDIO before starting the service.
    fun start() {
        worker("Live microphone") {
            val recorder = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(format(inputRate, AudioFormat.CHANNEL_IN_MONO))
                .setBufferSizeInBytes(maxOf(inputRate / 5, AudioRecord.getMinBufferSize(inputRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))).build()
            var echo: AcousticEchoCanceler? = null
            var track: AudioTrack? = null
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    echo = AcousticEchoCanceler.create(recorder.audioSessionId)
                    echo?.enabled = true
                }
                track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(format(outputRate, AudioFormat.CHANNEL_OUT_MONO)).build()
                player = track
                track.play()
                val sink = DataOutputStream(BufferedOutputStream(peer.outputStream))
                val pcm = ByteArray(inputRate / 50 * 2)
                var last: Mic? = null
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                while (!closed) {
                    val wasMuted = muted
                    val n = recorder.read(pcm, 0, pcm.size)
                    if (n <= 0 || closed) break
                    val state = mic
                    if (last != state) {
                        sink.writeInt(state.code)
                        last = state
                    }
                    if (state != Mic.LISTENING || wasMuted) pcm.fill(0)
                    sink.writeInt(n)
                    sink.write(pcm, 0, n)
                    sink.flush()
                }
            } finally {
                echo?.release()
                recorder.release()
                player = null
                track?.pause()
                track?.flush()
                track?.release()
            }
        }
    }
}
