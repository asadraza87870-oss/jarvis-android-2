package com.jarvis.assistant.live

import android.content.Context
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisVoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Opens a short Gemini Live session for the chosen voice, speaks the preview line, and closes cleanly.
 */
class VoicePreviewPlayer(
    context: Context,
    private val scope: CoroutineScope
) {
    private val audioRouter = AudioSessionRouter(context)
    private var activeClient: GeminiLiveClient? = null
    private var activePlayer: PcmPlayer? = null
    private var timeoutJob: Job? = null

    fun play(
        apiKey: String,
        voice: JarvisVoice,
        onStateChange: (JarvisVoice?, String?) -> Unit
    ) {
        stop()
        if (apiKey.isBlank()) {
            onStateChange(null, "add your api key in settings")
            return
        }

        val emit: (JarvisVoice?, String?) -> Unit = { v, err ->
            scope.launch(Dispatchers.Main) { onStateChange(v, err) }
        }

        emit(voice, null)
        audioRouter.activate()
        val player = PcmPlayer(onLevel = {})
        player.start()
        activePlayer = player

        val client = GeminiLiveClient()
        activeClient = client

        timeoutJob = scope.launch(Dispatchers.IO) {
            delay(12_000L)
            stop()
            emit(null, null)
        }

        client.connect(
            apiKey = apiKey,
            voiceName = voice.apiName,
            systemInstruction = "Speak warmly and naturally.",
            includeTools = false
        ) { event ->
            when (event) {
                is GeminiLiveEvent.SetupComplete -> {
                    client.sendUserTextTurn("Say only: Hi, this is my new voice.")
                }
                is GeminiLiveEvent.AudioChunk -> {
                    player.enqueue(event.pcmBytes)
                }
                is GeminiLiveEvent.TurnComplete -> {
                    scope.launch(Dispatchers.IO) {
                        var waited = 0
                        while (player.isPlaying() && waited < 40) {
                            delay(100)
                            waited++
                        }
                        stop()
                        emit(null, null)
                    }
                }
                is GeminiLiveEvent.Failure -> {
                    stop()
                    emit(null, event.message)
                }
                is GeminiLiveEvent.Closed -> {
                    stop()
                    emit(null, null)
                }
                else -> Unit
            }
        }
    }

    fun stop() {
        timeoutJob?.cancel()
        timeoutJob = null
        activeClient?.disconnect()
        activeClient = null
        activePlayer?.stop()
        activePlayer = null
        audioRouter.release()
    }
}
