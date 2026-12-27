package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Plays 24 kHz mono 16-bit PCM audio on an urgent-audio thread with instant barge-in interruption.
 */
class PcmPlayer(
    private val onLevel: (Float) -> Unit,
    private val onQueueDrained: () -> Unit = {}
) {
    private data class Chunk(val data: ByteArray, val gen: Int)

    private val queue = LinkedBlockingQueue<Chunk>()
    private val generation = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile
    private var speakingNow = false

    fun isPlaying(): Boolean = speakingNow || queue.isNotEmpty()

    fun start() {
        if (running.getAndSet(true)) return
        val minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        val bufferSize = maxOf(minBuf, SAMPLE_RATE / 5) // ~100ms cushion

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(ENCODING)
            .setChannelMask(CHANNEL)
            .build()

        val builder = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val audioTrack = runCatching { builder.build() }.getOrNull() ?: run {
            running.set(false)
            return
        }
        track = audioTrack
        runCatching { audioTrack.play() }

        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                while (running.get()) {
                    val chunk = queue.poll(60, TimeUnit.MILLISECONDS)
                    if (chunk == null) {
                        if (speakingNow) {
                            speakingNow = false
                            onLevel(0f)
                            onQueueDrained()
                        }
                        continue
                    }
                    if (chunk.gen != generation.get()) continue
                    speakingNow = true
                    onLevel(MicRecorder.computeRmsLevel(chunk.data, chunk.data.size))
                    val t = track ?: continue
                    var offset = 0
                    while (offset < chunk.data.size && running.get() && chunk.gen == generation.get()) {
                        val written = t.write(chunk.data, offset, chunk.data.size - offset)
                        if (written <= 0) break
                        offset += written
                    }
                }
            } finally {
                speakingNow = false
                onLevel(0f)
            }
        }, "JarvisPcmPlayer").apply { start() }
    }

    fun enqueue(pcmBytes: ByteArray) {
        if (!running.get() || pcmBytes.isEmpty()) return
        queue.offer(Chunk(pcmBytes, generation.get()))
    }

    /**
     * Immediately interrupts queued & buffered audio on barge-in.
     */
    fun interrupt() {
        generation.incrementAndGet()
        queue.clear()
        val t = track
        if (t != null) {
            runCatching {
                t.pause()
                t.flush()
                t.play()
            }
        }
        speakingNow = false
        onLevel(0f)
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        generation.incrementAndGet()
        queue.clear()
        thread?.let {
            if (it !== Thread.currentThread()) {
                runCatching { it.join(400) }
            }
        }
        thread = null
        runCatching {
            track?.pause()
            track?.flush()
            track?.stop()
            track?.release()
        }
        track = null
        speakingNow = false
        onLevel(0f)
    }

    companion object {
        const val SAMPLE_RATE = 24000
        private const val CHANNEL = AudioFormat.CHANNEL_OUT_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }
}
