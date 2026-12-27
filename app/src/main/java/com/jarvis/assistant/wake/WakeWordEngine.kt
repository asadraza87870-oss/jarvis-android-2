package com.jarvis.assistant.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

enum class WakeWordStatus(val label: String) {
    DISABLED("off"),
    MODEL_MISSING("model not bundled"),
    LOADING("loading model"),
    IDLE("idle"),
    LISTENING("listening for hey jarvis"),
    ERROR("wake error")
}

/**
 * Offline Vosk wake-word detector constrained to: "hey jarvis", "ok jarvis", "jarvis".
 * Ignores partialResult completely and fires ONLY on finalized exact matches.
 * Stops AudioRecord and closes Recognizer synchronously before live audio takes the mic.
 */
class WakeWordEngine(private val context: Context) {
    private val _status = MutableStateFlow(WakeWordStatus.DISABLED)
    val status: StateFlow<WakeWordStatus> = _status.asStateFlow()

    private val running = AtomicBoolean(false)
    private val stopLock = Any()

    @Volatile
    private var model: Model? = null
    private var workerThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var recognizer: Recognizer? = null

    val isModelBundled: Boolean by lazy { VoskModelLoader.isBundled(context) }

    fun syncWithPreference(enabled: Boolean) {
        if (!enabled) {
            stopSync()
            _status.value = WakeWordStatus.DISABLED
            return
        }
        if (!isModelBundled) {
            _status.value = WakeWordStatus.MODEL_MISSING
        } else if (!running.get() && _status.value == WakeWordStatus.DISABLED) {
            _status.value = WakeWordStatus.IDLE
        }
    }

    @SuppressLint("MissingPermission")
    fun start(onWakeDetected: () -> Unit, onError: (String) -> Unit = {}) {
        if (!isModelBundled) {
            _status.value = WakeWordStatus.MODEL_MISSING
            return
        }
        if (running.getAndSet(true)) return

        _status.value = WakeWordStatus.LOADING
        workerThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try {
                val loadedModel = model ?: VoskModelLoader.loadModel(context)?.also { model = it }
                if (loadedModel == null) {
                    running.set(false)
                    _status.value = WakeWordStatus.ERROR
                    onError("wake model failed to load")
                    return@Thread
                }
                if (!running.get()) {
                    _status.value = WakeWordStatus.IDLE
                    return@Thread
                }

                val rec = runCatching {
                    Recognizer(loadedModel, SAMPLE_RATE.toFloat(), GRAMMAR_JSON)
                }.getOrNull()
                if (rec == null) {
                    running.set(false)
                    _status.value = WakeWordStatus.ERROR
                    onError("wake recognizer failed")
                    return@Thread
                }
                recognizer = rec

                val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
                if (minBuffer <= 0) {
                    releaseAudioAndRecognizer()
                    running.set(false)
                    _status.value = WakeWordStatus.ERROR
                    onError("wake mic format unsupported")
                    return@Thread
                }
                val bufferSize = maxOf(minBuffer, CHUNK_BYTES * 4)

                val record = createRecorder(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufferSize)
                    ?: createRecorder(MediaRecorder.AudioSource.MIC, bufferSize)
                if (record == null) {
                    releaseAudioAndRecognizer()
                    running.set(false)
                    _status.value = WakeWordStatus.ERROR
                    onError("wake mic unavailable")
                    return@Thread
                }
                audioRecord = record

                runCatching { record.startRecording() }
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    releaseAudioAndRecognizer()
                    running.set(false)
                    _status.value = WakeWordStatus.ERROR
                    onError("wake mic failed to start")
                    return@Thread
                }

                _status.value = WakeWordStatus.LISTENING
                val buffer = ByteArray(CHUNK_BYTES)
                var woke = false

                while (running.get()) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read <= 0) {
                        if (read < 0) break
                        continue
                    }
                    // Ignore partialResult completely; only inspect finalized utterance JSON.
                    if (rec.acceptWaveForm(buffer, read)) {
                        val finalText = extractText(rec.result)
                        if (isExactWakeMatch(finalText)) {
                            woke = true
                            break
                        }
                    }
                }

                running.set(false)
                releaseAudioAndRecognizer()
                _status.value = WakeWordStatus.IDLE

                if (woke) {
                    onWakeDetected()
                }
            } catch (t: Throwable) {
                running.set(false)
                releaseAudioAndRecognizer()
                _status.value = WakeWordStatus.ERROR
                onError(t.message?.take(40)?.lowercase() ?: "wake error")
            }
        }, "JarvisWakeWord").apply { start() }
    }

    /**
     * Synchronously stops AudioRecord and closes Recognizer BEFORE live session takes the mic.
     */
    fun stopSync() {
        synchronized(stopLock) {
            running.set(false)
            runCatching { audioRecord?.stop() }
            val t = workerThread
            if (t != null && t !== Thread.currentThread()) {
                runCatching { t.join(800) }
            }
            workerThread = null
            releaseAudioAndRecognizer()
            if (_status.value == WakeWordStatus.LISTENING || _status.value == WakeWordStatus.LOADING) {
                _status.value = WakeWordStatus.IDLE
            }
        }
    }

    fun releaseModel() {
        stopSync()
        runCatching { model?.close() }
        model = null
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

    private fun releaseAudioAndRecognizer() {
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { recognizer?.close() }
        recognizer = null
    }

    private fun extractText(resultJson: String?): String {
        if (resultJson.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(resultJson).optString("text", "")
        }.getOrDefault("")
    }

    companion object {
        const val MODEL_ASSET_DIR = "model-en-us"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val CHUNK_BYTES = 3200 // 100 ms chunks at 16 kHz mono 16-bit
        val WAKE_PHRASES = listOf("hey jarvis", "ok jarvis", "jarvis")
        private const val GRAMMAR_JSON = "[\"hey jarvis\",\"ok jarvis\",\"jarvis\",\"[unk]\"]"

        fun isExactWakeMatch(finalUtterance: String?): Boolean {
            if (finalUtterance.isNullOrBlank()) return false
            val normalized = finalUtterance.trim().lowercase().replace(Regex("\\s+"), " ")
            return normalized in WAKE_PHRASES
        }
    }
}
