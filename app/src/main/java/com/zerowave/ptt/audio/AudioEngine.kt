package com.zerowave.ptt.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ultra-low-latency 16kHz 16-bit PCM Walkie-Talkie Audio Engine.
 * Strictly streams in RAM — never touches disk storage.
 */
class AudioEngine(private val scope: CoroutineScope) {

    companion object {
        const val SAMPLE_RATE = 16000
        const val FRAME_SAMPLES = 320 // 20ms per frame
        const val FRAME_BYTES = FRAME_SAMPLES * 2 // 640 bytes (16-bit PCM)
    }

    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    private var audioTrack: AudioTrack? = null
    private val trackLock = Any()

    @Volatile
    var isMuted: Boolean = false

    @SuppressLint("MissingPermission")
    fun startTransmit(onFrame: (pcmBytes: ByteArray, rmsNormalized: Float) -> Unit) {
        stopTransmit()

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 4)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }

        val sessionId = recorder.audioSessionId
        if (AcousticEchoCanceler.isAvailable()) {
            aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
        }
        if (NoiseSuppressor.isAvailable()) {
            ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
        }

        audioRecord = recorder
        recorder.startRecording()

        recordJob = scope.launch(Dispatchers.IO) {
            val buffer = ByteArray(FRAME_BYTES)
            while (isActive) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val frame = if (read == buffer.size) buffer.copyOf() else buffer.copyOf(read)
                    val rms = computeRmsNormalized(frame)
                    onFrame(frame, rms)
                }
            }
        }
    }

    fun stopTransmit() {
        recordJob?.cancel()
        recordJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            aec?.release()
            ns?.release()
            audioRecord?.release()
        } catch (_: Exception) {
        }
        aec = null
        ns = null
        audioRecord = null
    }

    private fun ensureAudioTrack(): AudioTrack? {
        synchronized(trackLock) {
            val existing = audioTrack
            if (existing != null && existing.state == AudioTrack.STATE_INITIALIZED) {
                if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    existing.play()
                }
                return existing
            }

            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAME_BYTES * 6)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf)
                .build()

            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track.play()
                audioTrack = track
                return track
            } else {
                track.release()
                return null
            }
        }
    }

    fun playPcmFrame(pcmBytes: ByteArray): Float {
        val rms = computeRmsNormalized(pcmBytes)
        if (isMuted) return rms
        try {
            ensureAudioTrack()?.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_NON_BLOCKING)
        } catch (_: Exception) {
        }
        return rms
    }

    /**
     * Synthesizes a subtle walkie-talkie chirp/roger beep directly in RAM.
     */
    fun playRogerBeep(isStart: Boolean) {
        if (isMuted) return
        scope.launch(Dispatchers.IO) {
            try {
                val freq = if (isStart) 880.0 else 620.0
                val durationMs = 55
                val samples = (SAMPLE_RATE * durationMs) / 1000
                val pcm = ByteArray(samples * 2)
                for (i in 0 until samples) {
                    val env = if (i < 80) i / 80.0 else if (i > samples - 120) (samples - i) / 120.0 else 1.0
                    val sample = (sin(2.0 * PI * freq * i / SAMPLE_RATE) * 4800.0 * env).toInt().toShort()
                    pcm[i * 2] = (sample.toInt() and 0xFF).toByte()
                    pcm[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
                }
                ensureAudioTrack()?.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        stopTransmit()
        synchronized(trackLock) {
            try {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.release()
            } catch (_: Exception) {
            }
            audioTrack = null
        }
    }

    private fun computeRmsNormalized(pcm: ByteArray): Float {
        if (pcm.size < 2) return 0f
        var sumSq = 0.0
        val count = pcm.size / 2
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble()
            sumSq += sample * sample
            i += 2
        }
        val rms = sqrt(sumSq / count)
        return min(1f, (rms / 9000.0).toFloat())
    }
}
