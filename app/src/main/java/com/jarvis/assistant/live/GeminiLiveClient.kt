package com.jarvis.assistant.live

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class LiveToolCall(
    val id: String,
    val name: String,
    val args: JSONObject
)

sealed interface GeminiLiveEvent {
    data object SetupComplete : GeminiLiveEvent
    data class AudioChunk(val pcmBytes: ByteArray) : GeminiLiveEvent
    data class InputTranscript(val text: String) : GeminiLiveEvent
    data object Interrupted : GeminiLiveEvent
    data object TurnComplete : GeminiLiveEvent
    data class ToolCall(val calls: List<LiveToolCall>) : GeminiLiveEvent
    data class GoAway(val timeLeft: String?) : GeminiLiveEvent
    data class Closed(val code: Int, val reason: String) : GeminiLiveEvent
    data class Failure(val message: String, val httpCode: Int? = null) : GeminiLiveEvent
}

/**
 * Direct OkHttp WebSocket client for Gemini Live bidirectional audio streaming.
 * Handles both text frames and UTF-8 binary frames as required by Gemini Live.
 */
class GeminiLiveClient(
    private val client: OkHttpClient = defaultHttpClient()
) {
    private var webSocket: WebSocket? = null

    fun connect(
        apiKey: String,
        voiceName: String,
        systemInstruction: String,
        includeTools: Boolean = true,
        onEvent: (GeminiLiveEvent) -> Unit
    ) {
        disconnect()
        val url = "$ENDPOINT?key=$apiKey"
        val request = Request.Builder().url(url).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = buildSetupPayload(voiceName, systemInstruction, includeTools)
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parseServerFrame(text, onEvent)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                // Gemini Live frequently sends UTF-8 JSON inside binary WebSocket frames.
                parseServerFrame(bytes.utf8(), onEvent)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
                onEvent(GeminiLiveEvent.Closed(code, reason.ifBlank { "closed $code" }))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onEvent(GeminiLiveEvent.Closed(code, reason.ifBlank { "closed $code" }))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val code = response?.code
                val msg = when {
                    code != null -> "ws error $code"
                    !t.message.isNullOrBlank() -> t.message!!.take(48).lowercase()
                    else -> "connection failed"
                }
                onEvent(GeminiLiveEvent.Failure(msg, code))
            }
        })
    }

    fun sendAudioChunkBase64(base64Pcm16k: String) {
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=16000")
                    .put("data", base64Pcm16k)
            )
        )
        webSocket?.send(payload.toString())
    }

    fun sendUserTextTurn(text: String) {
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", text)))
                    )
                )
                .put("turnComplete", true)
        )
        webSocket?.send(payload.toString())
    }

    fun sendToolResponse(callId: String, name: String, response: JSONObject) {
        val payload = JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", callId)
                        .put("name", name)
                        .put("response", response)
                )
            )
        )
        webSocket?.send(payload.toString())
    }

    fun disconnect() {
        runCatching { webSocket?.close(1000, "done") }
        webSocket = null
    }

    private fun buildSetupPayload(
        voiceName: String,
        systemInstruction: String,
        includeTools: Boolean
    ): JSONObject {
        val setup = JSONObject()
            .put("model", MODEL_ID)
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceName)
                            )
                        )
                    )
            )
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
            .put(
                "realtimeInputConfig",
                JSONObject().put(
                    "automaticActivityDetection",
                    JSONObject()
                        .put("disabled", false)
                        .put("silenceDurationMs", 600)
                )
            )
            .put("inputAudioTranscription", JSONObject())

        if (includeTools) {
            setup.put(
                "tools",
                JSONArray().put(
                    JSONObject().put("functionDeclarations", ToolDeclarations.buildJsonArray())
                )
            )
        }
        return JSONObject().put("setup", setup)
    }

    private fun parseServerFrame(raw: String, onEvent: (GeminiLiveEvent) -> Unit) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return

        if (json.has("setupComplete")) {
            onEvent(GeminiLiveEvent.SetupComplete)
        }

        json.optJSONObject("goAway")?.let { goAway ->
            onEvent(GeminiLiveEvent.GoAway(goAway.optString("timeLeft").ifBlank { null }))
        }

        json.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { callsJson ->
            val calls = mutableListOf<LiveToolCall>()
            for (i in 0 until callsJson.length()) {
                val c = callsJson.optJSONObject(i) ?: continue
                val id = c.optString("id")
                val name = c.optString("name")
                val args = c.optJSONObject("args") ?: JSONObject()
                if (name.isNotBlank()) calls.add(LiveToolCall(id, name, args))
            }
            if (calls.isNotEmpty()) {
                onEvent(GeminiLiveEvent.ToolCall(calls))
            }
        }

        json.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted", false)) {
                onEvent(GeminiLiveEvent.Interrupted)
            }
            sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let {
                onEvent(GeminiLiveEvent.InputTranscript(it))
            }
            sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inlineData = part.optJSONObject("inlineData") ?: continue
                    val mime = inlineData.optString("mimeType")
                    val data = inlineData.optString("data")
                    if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                        val pcm = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()
                        if (pcm != null && pcm.isNotEmpty()) {
                            onEvent(GeminiLiveEvent.AudioChunk(pcm))
                        }
                    }
                }
            }
            if (sc.optBoolean("turnComplete", false)) {
                onEvent(GeminiLiveEvent.TurnComplete)
            }
        }
    }

    companion object {
        const val ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val MODEL_ID = "models/gemini-3.1-flash-live-preview"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
