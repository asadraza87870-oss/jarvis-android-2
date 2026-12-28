package com.jarvis.assistant.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

data class SpeakerProfile(
    val name: String,
    val embedding: FloatArray,
    val enrolledAtMs: Long,
    val consented: Boolean
)

data class SpeakerMatchResult(
    val speakerName: String?,
    val confidence: Float,
    val isConfident: Boolean
)

/**
 * Stage 3 consent-based on-device Voice ID / Speaker Profile manager.
 * Computes a real spectral + pitch/ZCR acoustic vector from recorded 16kHz PCM samples.
 * Strictly for conversational personalization only — NEVER unlocks device, approves payments,
 * or replaces Android authentication.
 */
class SpeakerProfileManager(context: Context) {
    private val file = File(context.applicationContext.filesDir, FILE_NAME)

    private val _profiles = MutableStateFlow<List<SpeakerProfile>>(load())
    val profiles: StateFlow<List<SpeakerProfile>> = _profiles.asStateFlow()

    private val _activeSpeaker = MutableStateFlow<String?>(null)
    val activeSpeaker: StateFlow<String?> = _activeSpeaker.asStateFlow()

    private val _lastConfidence = MutableStateFlow(0f)
    val lastConfidence: StateFlow<Float> = _lastConfidence.asStateFlow()

    @SuppressLint("MissingPermission")
    suspend fun enrollFromMic(
        name: String,
        consented: Boolean,
        durationMs: Long = 3_000L
    ): Result<SpeakerProfile> = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        if (!consented) return@withContext Result.failure(IllegalArgumentException("consent required"))
        if (cleanName.isEmpty()) return@withContext Result.failure(IllegalArgumentException("name required"))

        val samples = capturePcmSamples(durationMs)
            ?: return@withContext Result.failure(IllegalStateException("microphone unavailable"))
        if (samples.size < SAMPLE_RATE) {
            return@withContext Result.failure(IllegalStateException("sample too short, speak clearly"))
        }
        val embedding = computeAcousticEmbedding(samples)
            ?: return@withContext Result.failure(IllegalStateException("voice too quiet, try again"))

        val profile = SpeakerProfile(
            name = cleanName,
            embedding = embedding,
            enrolledAtMs = System.currentTimeMillis(),
            consented = true
        )
        val updated = listOf(profile) + _profiles.value.filterNot {
            it.name.equals(cleanName, ignoreCase = true)
        }
        persist(updated)
        Result.success(profile)
    }

    @SuppressLint("MissingPermission")
    suspend fun identifyFromMic(durationMs: Long = 2_000L): SpeakerMatchResult =
        withContext(Dispatchers.IO) {
            val current = _profiles.value
            if (current.isEmpty()) {
                _activeSpeaker.value = null
                _lastConfidence.value = 0f
                return@withContext SpeakerMatchResult(null, 0f, false)
            }
            val samples = capturePcmSamples(durationMs)
                ?: return@withContext SpeakerMatchResult(null, 0f, false)
            val probe = computeAcousticEmbedding(samples)
                ?: return@withContext SpeakerMatchResult(null, 0f, false)
            val match = matchEmbedding(probe, current)
            _activeSpeaker.value = if (match.isConfident) match.speakerName else null
            _lastConfidence.value = match.confidence
            match
        }

    fun deleteProfile(name: String) {
        val updated = _profiles.value.filterNot { it.name.equals(name, ignoreCase = true) }
        persist(updated)
        if (_activeSpeaker.value.equals(name, ignoreCase = true)) {
            _activeSpeaker.value = null
            _lastConfidence.value = 0f
        }
    }

    fun clearActiveSpeaker() {
        _activeSpeaker.value = null
        _lastConfidence.value = 0f
    }

    @SuppressLint("MissingPermission")
    private fun capturePcmSamples(durationMs: Long): ShortArray? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val targetSamples = ((SAMPLE_RATE * durationMs) / 1000L).toInt()
        val out = ShortArray(targetSamples)

        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, 4096)
            )
        }.getOrNull() ?: return null

        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return null
        }

        return try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) return null
            var offset = 0
            while (offset < targetSamples) {
                val read = rec.read(out, offset, minOf(1024, targetSamples - offset))
                if (read <= 0) break
                offset += read
            }
            out.copyOf(offset)
        } finally {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }

    private fun load(): List<SpeakerProfile> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val vecJson = o.optJSONArray("embedding") ?: continue
                    val vec = FloatArray(vecJson.length()) { vecJson.optDouble(it, 0.0).toFloat() }
                    add(
                        SpeakerProfile(
                            name = o.optString("name"),
                            embedding = vec,
                            enrolledAtMs = o.optLong("enrolledAtMs", 0L),
                            consented = o.optBoolean("consented", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<SpeakerProfile>) {
        _profiles.value = list
        runCatching {
            val arr = JSONArray()
            for (p in list) {
                val vec = JSONArray()
                for (v in p.embedding) vec.put(v.toDouble())
                arr.put(
                    JSONObject()
                        .put("name", p.name)
                        .put("embedding", vec)
                        .put("enrolledAtMs", p.enrolledAtMs)
                        .put("consented", p.consented)
                )
            }
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        private const val FILE_NAME = "jarvis_speakers.json"
        private const val SAMPLE_RATE = 16000
        private const val BANDS = 16
        private const val FRAME_SIZE = 512
        const val CONFIDENCE_THRESHOLD = 0.86f

        /**
         * Extracts a normalized 18-dim acoustic feature vector (16 log-energy frequency bands + ZCR + RMS).
         */
        fun computeAcousticEmbedding(samples: ShortArray): FloatArray? {
            if (samples.size < FRAME_SIZE) return null
            val bins = FloatArray(BANDS)
            var zcrSum = 0.0
            var rmsSum = 0.0
            var activeFrames = 0

            val freqCutoffs = FloatArray(BANDS + 1) { b ->
                120f + (b.toFloat() / BANDS) * 3800f
            }

            var start = 0
            while (start + FRAME_SIZE <= samples.size) {
                var energy = 0.0
                var crossings = 0
                for (i in 0 until FRAME_SIZE) {
                    val v = samples[start + i] / 32768.0
                    energy += v * v
                    if (i > 0 && ((samples[start + i] >= 0) != (samples[start + i - 1] >= 0))) {
                        crossings++
                    }
                }
                val rms = sqrt(energy / FRAME_SIZE)
                if (rms > 0.015) {
                    activeFrames++
                    rmsSum += rms
                    zcrSum += crossings.toDouble() / FRAME_SIZE
                    // Goertzel-like band energy estimates centered in each band
                    for (b in 0 until BANDS) {
                        val centerHz = (freqCutoffs[b] + freqCutoffs[b + 1]) * 0.5f
                        var re = 0.0
                        var im = 0.0
                        val omega = 2.0 * Math.PI * centerHz / SAMPLE_RATE
                        for (n in 0 until FRAME_SIZE step 2) {
                            val x = samples[start + n] / 32768.0
                            val w = 0.54 - 0.46 * cos(2.0 * Math.PI * n / FRAME_SIZE)
                            re += x * w * cos(omega * n)
                            im -= x * w * sin(omega * n)
                        }
                        val mag = sqrt(re * re + im * im)
                        bins[b] += ln(1.0 + mag).toFloat()
                    }
                }
                start += FRAME_SIZE
            }

            if (activeFrames < 3) return null

            val raw = FloatArray(BANDS + 2)
            for (b in 0 until BANDS) {
                raw[b] = bins[b] / activeFrames
            }
            raw[BANDS] = (zcrSum / activeFrames).toFloat()
            raw[BANDS + 1] = (rmsSum / activeFrames).toFloat()

            val norm = sqrt(raw.fold(0f) { acc, v -> acc + v * v })
            if (norm <= 1e-6f) return null
            for (i in raw.indices) raw[i] /= norm
            return raw
        }

        fun matchEmbedding(
            probe: FloatArray,
            profiles: List<SpeakerProfile>
        ): SpeakerMatchResult {
            var bestName: String? = null
            var bestScore = -1f
            for (p in profiles) {
                val score = cosineSimilarity(probe, p.embedding)
                if (score > bestScore) {
                    bestScore = score
                    bestName = p.name
                }
            }
            val confident = bestName != null && bestScore >= CONFIDENCE_THRESHOLD
            return SpeakerMatchResult(
                speakerName = if (confident) bestName else null,
                confidence = bestScore.coerceIn(0f, 1f),
                isConfident = confident
            )
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
            if (a.size != b.size || a.isEmpty()) return 0f
            var dot = 0f
            var na = 0f
            var nb = 0f
            for (i in a.indices) {
                dot += a[i] * b[i]
                na += a[i] * a[i]
                nb += b[i] * b[i]
            }
            val denom = sqrt(na * nb)
            return if (denom <= 1e-6f) 0f else dot / denom
        }
    }
}
