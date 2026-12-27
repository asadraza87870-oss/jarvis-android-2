package com.jarvis.assistant.live

import com.jarvis.assistant.data.JarvisVoice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

sealed interface ApiKeyTestResult {
    data object Ok : ApiKeyTestResult
    data class Failed(val reason: String) : ApiKeyTestResult
}

/**
 * Opens a real Gemini Live WebSocket, waits up to 9s for setupComplete, closes cleanly,
 * and returns real pass/fail status.
 */
object ApiKeyTester {
    private const val TIMEOUT_MS = 9_000L

    suspend fun test(apiKey: String, voice: JarvisVoice = JarvisVoice.DEFAULT): ApiKeyTestResult {
        val cleaned = apiKey.trim()
        if (cleaned.isEmpty()) return ApiKeyTestResult.Failed("key empty")

        val client = GeminiLiveClient()
        val deferred = CompletableDeferred<ApiKeyTestResult>()

        client.connect(
            apiKey = cleaned,
            voiceName = voice.apiName,
            systemInstruction = "Respond briefly.",
            includeTools = false
        ) { event ->
            if (!deferred.isCompleted) {
                when (event) {
                    is GeminiLiveEvent.SetupComplete -> deferred.complete(ApiKeyTestResult.Ok)
                    is GeminiLiveEvent.Failure -> deferred.complete(ApiKeyTestResult.Failed(event.message))
                    is GeminiLiveEvent.Closed -> deferred.complete(ApiKeyTestResult.Failed(event.reason))
                    else -> Unit
                }
            }
        }

        val result = withTimeoutOrNull(TIMEOUT_MS) { deferred.await() }
            ?: ApiKeyTestResult.Failed("timeout")
        client.disconnect()
        return result
    }
}
