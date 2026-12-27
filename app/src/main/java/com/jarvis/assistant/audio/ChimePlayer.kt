package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays a short, subtle monochrome two-tone synthetic chime while connecting.
 */
object ChimePlayer {
    private const val SAMPLE_RATE = 24000

    fun playConnectChime() {
        thread(name = "JarvisChime", isDaemon = true) {
            val tone1 = generateTone(523.25, 70, 0.14)
            val gap = ShortArray(SAMPLE_RATE / 40) // 25ms gap
            val tone2 = generateTone(659.25, 95, 0.14)
            val samples = ShortArray(tone1.size + gap.size + tone2.size)
            System.arraycopy(tone1, 0, samples, 0, tone1.size)
            System.arraycopy(tone2, 0, samples, tone1.size + gap.size, tone2.size)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrNull() ?: return@thread

            runCatching {
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(240)
            }
            runCatching {
                track.stop()
                track.release()
            }
        }
    }

    private fun generateTone(freqHz: Double, durationMs: Int, amplitude: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val fadeSamples = minOf(count / 4, SAMPLE_RATE / 200)
        return ShortArray(count) { i ->
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val s = sin(2.0 * PI * freqHz * i / SAMPLE_RATE) * amplitude * env
            (s * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
