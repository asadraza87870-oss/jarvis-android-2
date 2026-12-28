package com.jarvis.assistant.live

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.ApiKeyStore
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.service.JarvisForegroundService
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.wake.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Central voice orchestrator enforcing strictly ONE mic owner at a time:
 * WakeWordEngine <-> LiveVoiceSession.
 */
class JarvisController private constructor(private val appContext: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val preferences = JarvisPreferences(appContext)
    val apiKeyStore = ApiKeyStore(appContext)
    val wakeWordEngine = WakeWordEngine(appContext)
    val voicePreviewPlayer = VoicePreviewPlayer(appContext, scope)
    val memoryStore = com.jarvis.assistant.data.MemoryStore(appContext)
    val speakerManager = com.jarvis.assistant.wake.SpeakerProfileManager(appContext)
    val taskPlanManager = com.jarvis.assistant.tools.TaskPlanManager(appContext)
    val socialIntegration = com.jarvis.assistant.tools.SocialIntegration(appContext)

    private val audioRouter = AudioSessionRouter(appContext)
    private val liveClient = GeminiLiveClient()
    private val micLock = Any()

    private val _orbState = MutableStateFlow(OrbState.STANDBY)
    val orbState: StateFlow<OrbState> = _orbState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _transientError = MutableStateFlow<String?>(null)
    val transientError: StateFlow<String?> = _transientError.asStateFlow()

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive: StateFlow<Boolean> = _sessionActive.asStateFlow()

    private val _statusOverride = MutableStateFlow<String?>(null)
    val statusOverride: StateFlow<String?> = _statusOverride.asStateFlow()

    private var micRecorder: MicRecorder? = null
    private var pcmPlayer: PcmPlayer? = null
    private var silenceJob: Job? = null
    private var errorJob: Job? = null
    private var reconnectCount = 0
    private var pendingVoiceSwitch: JarvisVoice? = null
    private var intentionallyStopping = false

    private val toolDispatcher = ToolDispatcher(
        context = appContext,
        memoryStore = memoryStore,
        speakerManager = speakerManager,
        taskPlanManager = taskPlanManager,
        socialIntegration = socialIntegration,
        onVoiceChangeRequested = { newVoice ->
            preferences.setVoice(newVoice)
            pendingVoiceSwitch = newVoice
        },
        onTaskDone = { /* Spoken confirmation follows toolResponse */ }
    )

    init {
        wakeWordEngine.syncWithPreference(preferences.wakeWordEnabled.value)
    }

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun setWakeWordEnabled(enabled: Boolean) {
        preferences.setWakeWordEnabled(enabled)
        if (enabled) {
            ensureBackgroundWakeWordRunning()
        } else {
            wakeWordEngine.stopSync()
            wakeWordEngine.syncWithPreference(false)
            if (!_sessionActive.value) {
                JarvisForegroundService.stop(appContext)
            }
        }
    }

    /**
     * Starts offline Vosk background wake listening inside the visible microphone foreground service
     * whenever wake word is enabled, mic permission is granted, and no live session is active.
     */
    fun ensureBackgroundWakeWordRunning() {
        synchronized(micLock) {
            if (!preferences.wakeWordEnabled.value) {
                wakeWordEngine.syncWithPreference(false)
                return
            }
            if (!hasRecordAudioPermission() || _sessionActive.value) return
            if (!wakeWordEngine.isModelBundled) {
                wakeWordEngine.syncWithPreference(true)
                return
            }

            JarvisForegroundService.start(appContext, "listening for hey jarvis")
            wakeWordEngine.start(
                onWakeDetected = {
                    scope.launch {
                        startLiveSession(playChime = true)
                    }
                },
                onError = { err -> showTransientError(err) }
            )
        }
    }

    fun toggleSession() {
        if (_sessionActive.value) {
            stopSessionAndCancelTools(resumeWakeWord = true)
        } else {
            startLiveSession(playChime = true)
        }
    }

    fun startLiveSession(playChime: Boolean = true) {
        val key = apiKeyStore.get()
        if (key.isNullOrBlank()) {
            showTransientError("add your api key in settings")
            return
        }
        if (!hasRecordAudioPermission()) {
            showTransientError("microphone permission needed")
            return
        }

        synchronized(micLock) {
            if (_sessionActive.value) return
            voicePreviewPlayer.stop()
            // Strictly release wake-word AudioRecord + Recognizer BEFORE live mic starts.
            wakeWordEngine.stopSync()
            toolDispatcher.resetTaskCounters()

            intentionallyStopping = false
            _sessionActive.value = true
            _transientError.value = null
            _statusOverride.value = "connecting"
            _orbState.value = OrbState.THINKING
        }

        JarvisForegroundService.start(appContext, "voice session active")
        audioRouter.activate()
        if (playChime) ChimePlayer.playConnectChime()

        val player = PcmPlayer(
            onLevel = { level ->
                if (_orbState.value == OrbState.SPEAKING) _audioLevel.value = level
            },
            onQueueDrained = {
                if (_sessionActive.value && pendingVoiceSwitch != null) {
                    val switchTo = pendingVoiceSwitch
                    pendingVoiceSwitch = null
                    if (switchTo != null) {
                        reconnectWithVoice(switchTo)
                        return@PcmPlayer
                    }
                }
                if (_sessionActive.value) {
                    _orbState.value = OrbState.LISTENING
                    resetSilenceTimer()
                }
            }
        ).apply { start() }
        pcmPlayer = player

        val recorder = MicRecorder(
            onPcmChunkBase64 = { chunk -> liveClient.sendAudioChunkBase64(chunk) },
            onLevel = { level ->
                if (_orbState.value == OrbState.LISTENING) _audioLevel.value = level
                if (level > 0.14f) resetSilenceTimer()
            },
            onError = { err -> showTransientError(err) }
        )
        micRecorder = recorder

        val voice = preferences.selectedVoice.value
        val prompt = buildSessionPrompt()

        liveClient.connect(
            apiKey = key,
            voiceName = voice.apiName,
            systemInstruction = prompt,
            includeTools = true,
            onEvent = ::handleLiveEvent
        )
    }

    private fun buildSessionPrompt(): String {
        val guest = memoryStore.guestMode.value
        val speaker = if (guest) com.jarvis.assistant.data.MemoryStore.GUEST_SPEAKER
        else speakerManager.activeSpeaker.value ?: com.jarvis.assistant.data.MemoryStore.OWNER_SPEAKER
        val visibleMemories = memoryStore.recall(
            query = "",
            activeSpeaker = speaker,
            allowPrivate = !guest && memoryStore.privateUnlocked.value
        ).take(8).joinToString("\n") { "  • ${it.topic}: ${it.content}" }

        val activeTasks = taskPlanManager.tasks.value
            .filter { it.state != com.jarvis.assistant.tools.TaskState.COMPLETED && it.state != com.jarvis.assistant.tools.TaskState.CANCELLED }
            .take(5)
            .joinToString("\n") { "  • [${it.id}] ${it.title} (${it.state.label}) next: ${it.nextPendingStep()?.description ?: "done"}" }

        return PromptBuilder.build(
            activeSpeaker = speakerManager.activeSpeaker.value,
            guestMode = guest,
            memorySummary = visibleMemories,
            activeTaskSummary = activeTasks
        )
    }

    /**
     * Stops active live session and optionally resumes offline wake-word listening.
     */
    fun stopSessionAndCancelTools(resumeWakeWord: Boolean = true) {
        synchronized(micLock) {
            intentionallyStopping = true
            pendingVoiceSwitch = null
            reconnectCount = 0
            toolDispatcher.cancelActiveTask()
            silenceJob?.cancel()
            silenceJob = null

            liveClient.disconnect()
            micRecorder?.stop()
            micRecorder = null
            pcmPlayer?.stop()
            pcmPlayer = null
            audioRouter.release()

            _sessionActive.value = false
            _statusOverride.value = null
            _audioLevel.value = 0f
            _orbState.value = OrbState.STANDBY
        }

        if (resumeWakeWord && preferences.wakeWordEnabled.value && hasRecordAudioPermission()) {
            ensureBackgroundWakeWordRunning()
        } else {
            wakeWordEngine.stopSync()
            wakeWordEngine.syncWithPreference(preferences.wakeWordEnabled.value)
            JarvisForegroundService.stop(appContext)
        }
    }

    /**
     * Full stop triggered from the notification Stop button: stops live audio, cancels tools,
     * turns off background wake listening, and exits the foreground service completely.
     */
    fun stopAll() {
        preferences.setWakeWordEnabled(false)
        stopSessionAndCancelTools(resumeWakeWord = false)
    }

    private fun handleLiveEvent(event: GeminiLiveEvent) {
        when (event) {
            is GeminiLiveEvent.SetupComplete -> {
                reconnectCount = 0
                _statusOverride.value = null
                _orbState.value = OrbState.LISTENING
                JarvisForegroundService.updateStatus(appContext, "listening")
                micRecorder?.start()
                resetSilenceTimer()
            }
            is GeminiLiveEvent.AudioChunk -> {
                silenceJob?.cancel()
                _orbState.value = OrbState.SPEAKING
                pcmPlayer?.enqueue(event.pcmBytes)
            }
            is GeminiLiveEvent.InputTranscript -> {
                resetSilenceTimer()
                if (_orbState.value == OrbState.LISTENING) {
                    _orbState.value = OrbState.THINKING
                }
            }
            is GeminiLiveEvent.Interrupted -> {
                pcmPlayer?.interrupt()
                _orbState.value = OrbState.LISTENING
                _audioLevel.value = 0f
                resetSilenceTimer()
            }
            is GeminiLiveEvent.TurnComplete -> {
                if (pendingVoiceSwitch != null && pcmPlayer?.isPlaying() != true) {
                    val switchTo = pendingVoiceSwitch
                    pendingVoiceSwitch = null
                    if (switchTo != null) {
                        reconnectWithVoice(switchTo)
                        return
                    }
                }
                if (pcmPlayer?.isPlaying() != true && _sessionActive.value) {
                    _orbState.value = OrbState.LISTENING
                    resetSilenceTimer()
                }
            }
            is GeminiLiveEvent.ToolCall -> {
                silenceJob?.cancel()
                _orbState.value = OrbState.THINKING
                scope.launch {
                    for (call in event.calls) {
                        val response = toolDispatcher.dispatch(call)
                        liveClient.sendToolResponse(call.id, call.name, response)
                    }
                }
            }
            is GeminiLiveEvent.GoAway -> {
                attemptQuietReconnect("session refreshing")
            }
            is GeminiLiveEvent.Closed -> {
                if (!intentionallyStopping && _sessionActive.value) {
                    if (event.code != 1000) showTransientError(event.reason)
                    stopSessionAndCancelTools(resumeWakeWord = true)
                }
            }
            is GeminiLiveEvent.Failure -> {
                if (!intentionallyStopping && _sessionActive.value) {
                    if (event.httpCode == null && reconnectCount < MAX_RECONNECTS) {
                        attemptQuietReconnect(event.message)
                    } else {
                        showTransientError(event.message)
                        stopSessionAndCancelTools(resumeWakeWord = true)
                    }
                }
            }
        }
    }

    private fun reconnectWithVoice(voice: JarvisVoice) {
        val key = apiKeyStore.get() ?: return stopSessionAndCancelTools(resumeWakeWord = true)
        _statusOverride.value = "switching voice"
        _orbState.value = OrbState.THINKING
        liveClient.disconnect()
        liveClient.connect(
            apiKey = key,
            voiceName = voice.apiName,
            systemInstruction = buildSessionPrompt(),
            includeTools = true,
            onEvent = ::handleLiveEvent
        )
    }

    private fun attemptQuietReconnect(reason: String) {
        if (reconnectCount >= MAX_RECONNECTS) {
            showTransientError(reason)
            stopSessionAndCancelTools(resumeWakeWord = true)
            return
        }
        val key = apiKeyStore.get() ?: return stopSessionAndCancelTools(resumeWakeWord = true)
        reconnectCount++
        scope.launch {
            delay(500L)
            if (!_sessionActive.value || intentionallyStopping) return@launch
            liveClient.connect(
                apiKey = key,
                voiceName = preferences.selectedVoice.value.apiName,
                systemInstruction = buildSessionPrompt(),
                includeTools = true,
                onEvent = ::handleLiveEvent
            )
        }
    }

    private fun resetSilenceTimer() {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            delay(SILENCE_TIMEOUT_MS)
            if (_sessionActive.value && _orbState.value == OrbState.LISTENING) {
                stopSessionAndCancelTools(resumeWakeWord = true)
            }
        }
    }

    fun showTransientError(message: String) {
        errorJob?.cancel()
        _transientError.value = message.lowercase()
        errorJob = scope.launch {
            delay(ERROR_DISPLAY_MS)
            _transientError.value = null
        }
    }

    companion object {
        private const val SILENCE_TIMEOUT_MS = 10_000L
        private const val ERROR_DISPLAY_MS = 4_500L
        private const val MAX_RECONNECTS = 2

        @Volatile
        private var instance: JarvisController? = null

        fun getInstance(context: Context): JarvisController {
            return instance ?: synchronized(this) {
                instance ?: JarvisController(context.applicationContext).also { instance = it }
            }
        }
    }
}
