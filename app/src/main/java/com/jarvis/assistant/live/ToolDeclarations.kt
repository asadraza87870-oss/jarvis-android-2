package com.jarvis.assistant.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * Gemini Live functionDeclarations for all 16 core Jarvis tools.
 */
object ToolDeclarations {
    fun buildJsonArray(): JSONArray {
        return JSONArray().apply {
            put(fn("inspect_screen", "Read visible interactive elements on the current screen.", JSONObject()))
            put(
                fn(
                    "tap",
                    "Tap an element by its number and exact label from the latest screen list.",
                    JSONObject()
                        .put("number", intProp("Element index from inspect_screen"))
                        .put("label", strProp("Exact label of the element"))
                        .put("mode", strProp("Optional mode: click or long_click"))
                        .put("user_confirmed", boolProp("True only after explicit user confirmation for risky actions")),
                    listOf("number", "label")
                )
            )
            put(
                fn(
                    "type_text",
                    "Type text into an editable field by element number and exact label.",
                    JSONObject()
                        .put("number", intProp("Element index from inspect_screen"))
                        .put("label", strProp("Exact label of the input field"))
                        .put("text", strProp("Text to enter"))
                        .put("submit", boolProp("Whether to submit/enter after typing"))
                        .put("clear_first", boolProp("Whether to clear existing text first")),
                    listOf("number", "label", "text")
                )
            )
            put(
                fn(
                    "scroll",
                    "Scroll the active screen.",
                    JSONObject()
                        .put("direction", strProp("up, down, left, or right"))
                        .put("amount", strProp("small, medium, or large")),
                    listOf("direction")
                )
            )
            put(
                fn(
                    "press_key",
                    "Press a global navigation key.",
                    JSONObject().put("key", strProp("back, home, or recents")),
                    listOf("key")
                )
            )
            put(
                fn(
                    "wait",
                    "Wait briefly for a loading screen to settle.",
                    JSONObject().put("ms", intProp("Milliseconds to wait (max 3000)")),
                    listOf("ms")
                )
            )
            put(
                fn(
                    "open_app",
                    "Open an installed app by name or package name.",
                    JSONObject().put("app_name", strProp("App display name or package")),
                    listOf("app_name")
                )
            )
            put(
                fn(
                    "open_url",
                    "Open an http or https URL in the browser or matching app.",
                    JSONObject().put("url", strProp("Full http/https URL")),
                    listOf("url")
                )
            )
            put(
                fn(
                    "media_control",
                    "Control active media playback.",
                    JSONObject().put("action", strProp("play, pause, toggle, next, or previous")),
                    listOf("action")
                )
            )
            put(
                fn(
                    "set_volume",
                    "Set or adjust Android media volume and read back the real value.",
                    JSONObject()
                        .put("percent", intProp("Target percent 0..100"))
                        .put("direction", strProp("Optional relative step: up, down, mute, or max"))
                )
            )
            put(
                fn(
                    "set_flashlight",
                    "Turn the device torch on or off.",
                    JSONObject().put("on", boolProp("True for on, false for off")),
                    listOf("on")
                )
            )
            put(
                fn(
                    "set_alarm",
                    "Hand off an alarm request to the phone's Clock app.",
                    JSONObject()
                        .put("hour", intProp("Hour in 24-hour format (0..23)"))
                        .put("minute", intProp("Minute (0..59)"))
                        .put("label", strProp("Optional alarm label")),
                    listOf("hour", "minute")
                )
            )
            put(
                fn(
                    "set_timer",
                    "Hand off a timer request to the phone's Clock app.",
                    JSONObject()
                        .put("seconds", intProp("Duration in seconds"))
                        .put("label", strProp("Optional timer label")),
                    listOf("seconds")
                )
            )
            put(
                fn(
                    "call_contact",
                    "Place a call to a saved contact name after user confirmation.",
                    JSONObject()
                        .put("name", strProp("Exact contact name or phone number"))
                        .put("user_confirmed", boolProp("True only after user explicitly confirmed the call")),
                    listOf("name")
                )
            )
            put(
                fn(
                    "set_voice",
                    "Switch Jarvis voice among Aoede, Charon, Kore, Fenrir, Puck, Leda, Orus, Zephyr.",
                    JSONObject().put("name", strProp("Voice name")),
                    listOf("name")
                )
            )
            put(
                fn(
                    "task_done",
                    "Signal once that the requested task is proven complete.",
                    JSONObject().put("summary", strProp("Short summary of what was verified complete")),
                    listOf("summary")
                )
            )
        }
    }

    private fun fn(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String> = emptyList()
    ): JSONObject {
        val params = JSONObject()
            .put("type", "OBJECT")
            .put("properties", properties)
        if (required.isNotEmpty()) {
            params.put("required", JSONArray(required))
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", params)
    }

    private fun strProp(desc: String) = JSONObject().put("type", "STRING").put("description", desc)
    private fun intProp(desc: String) = JSONObject().put("type", "INTEGER").put("description", desc)
    private fun boolProp(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)
}
