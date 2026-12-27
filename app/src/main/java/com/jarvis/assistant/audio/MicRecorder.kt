package com.jarvis.assistant.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono 16-bit PCM in 20 ms chunks (640 bytes) on an urgent-audio thread.
 * Enables AEC & NS when available and mutes sending for the first 180 ms so the start chime does not echo.
 */
class MicRecorder(
    private val onPcmChunkBase64: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onError: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var recorder: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running.getAndSet(true)) return true

        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        if (minBuffer <= 0) {
            running.set(false)
            onError("mic format unsupported")
            return false
        }
        val bufferSize = maxOf(minBuffer, CHUNK_BYTES * 4)

        val record = createRecorder(MediaRecorder.AudioSource.VOICE_COMMUNICATION, bufferSize)
            ?: createRecorder(MediaRecorder.AudioSource.MIC, bufferSize)

        if (record == null) {
            running.set(false)
            onError("mic unavailable")
            return false
        }

        recorder = record
        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true }
            }
        }

        runCatching { record.startRecording() }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            releaseResources()
            running.set(false)
            onError("mic failed to start")
            return false
        }

        val muteUntilMs = System.currentTimeMillis() + START_MUTE_MS
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(CHUNK_BYTES)
            try {
                while (running.get()) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val level = computeRmsLevel(buffer, read)
                        onLevel(level)
                        if (System.currentTimeMillis() >= muteUntilMs) {
                            val encoded = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                            onPcmChunkBase64(encoded)
                        }
                    } else if (read < 0) {
                        onError("mic read error $read")
                        break
                    }
                }
            } finally {
                onLevel(0f)
                releaseResources()
            }
        }, "JarvisMicRecorder").apply { start() }

        return true
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { recorder?.stop() }
        thread?.let {
            if (it !== Thread.currentThread()) {
                runCatching { it.join(400) }
            }
        }
        thread = null
        releaseResources()
        onLevel(0f)
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(source: Int, bufferSize: Int): AudioRecord? {
        return runCatching {
            val candidate = AudioRecord(source, SAMPLE_RATE, CHANNEL, ENCODING, bufferSize)
            if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                candidate
            } else {
                candidate.release()
                null
            }
        }.getOrNull()
    }

    private fun releaseResources() {
        runCatching { aec?.release() }
        aec = null
        runCatching { ns?.release() }
        ns = null
        runCatching { recorder?.release() }
        recorder = null
    }

    companion object {
        const val SAMPLE_RATE = 16000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val CHUNK_BYTES = 640 // 20 ms at 16 kHz mono 16-bit
        private const val START_MUTE_MS = 180L

        fun computeRmsLevel(pcmBytes: ByteArray, length: Int): Float {
            val samples = length / 2
            if (samples <= 0) return 0f
            var sum = 0.0
            var i = 0
            while (i + 1 < length) {
                val lo = pcmBytes[i].toInt() and 0xFF
                val hi = pcmBytes[i + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
                sum += sample * sample
                i += 2
            }
            val rms = sqrt(sum / samples).toFloat()
            return (rms * 3.8f).coerceIn(0f, 1f)
        }
    }
}
