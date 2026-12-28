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
            // --- Upgrade Addendum Stage 2-7 Tools ---
            put(
                fn(
                    "remember_fact",
                    "Save an owner-approved preference, project context, or fact. Never stores passwords, PINs, OTPs, API keys, or card numbers.",
                    JSONObject()
                        .put("topic", strProp("Short topic label"))
                        .put("content", strProp("Fact or preference to remember"))
                        .put("is_private", boolProp("True if private to owner profile only")),
                    listOf("topic", "content")
                )
            )
            put(
                fn(
                    "recall_memories",
                    "Recall saved memories matching a query for the active speaker only.",
                    JSONObject().put("query", strProp("Keyword or empty for all visible memories"))
                )
            )
            put(
                fn(
                    "update_memory",
                    "Correct an existing memory by its id.",
                    JSONObject()
                        .put("id", strProp("Memory id from recall_memories"))
                        .put("content", strProp("Corrected memory content")),
                    listOf("id", "content")
                )
            )
            put(
                fn(
                    "delete_memory",
                    "Delete a saved memory by its id.",
                    JSONObject().put("id", strProp("Memory id to delete")),
                    listOf("id")
                )
            )
            put(fn("get_active_speaker", "Return the currently identified speaker profile and whether guest mode is active.", JSONObject()))
            put(
                fn(
                    "set_guest_mode",
                    "Enable or disable guest mode so Asad's private memories stay hidden.",
                    JSONObject().put("enabled", boolProp("True for guest mode, false for owner mode")),
                    listOf("enabled")
                )
            )
            put(
                fn(
                    "create_task_plan",
                    "Create and persist a short multi-step task plan with optional trade-off choices before consequential decisions.",
                    JSONObject()
                        .put("title", strProp("Task title"))
                        .put("steps_csv", strProp("Semicolon-separated ordered steps"))
                        .put("permissions_needed", strProp("Optional comma-separated Android permissions"))
                        .put("options_csv", strProp("Optional semicolon-separated choices for owner"))
                        .put("recommended_option", strProp("Recommended option with short reason")),
                    listOf("title", "steps_csv")
                )
            )
            put(
                fn(
                    "update_task_step",
                    "Verify and update a step in a saved task plan. Evidence is required before marking done.",
                    JSONObject()
                        .put("task_id", strProp("Task id"))
                        .put("step_index", intProp("1-based step index"))
                        .put("done", boolProp("True only when verified complete"))
                        .put("evidence", strProp("Real outcome/evidence observed"))
                        .put("state", strProp("Optional task state: running, waiting_for_owner, paused, failed, completed, cancelled")),
                    listOf("task_id", "step_index", "done", "evidence")
                )
            )
            put(fn("get_task_status", "List active, paused, and recent saved task plans.", JSONObject()))
            put(fn("get_device_status", "Read real Android clock, battery, charging, temperature, network, media volume, and storage.", JSONObject()))
            put(fn("analyze_storage", "Report real device storage usage and safe Jarvis cache cleanup candidates without deleting personal files.", JSONObject()))
            put(
                fn(
                    "web_research",
                    "Search real-time public sources (Wikipedia/DuckDuckGo) with source URLs and uncertainty notice.",
                    JSONObject().put("query", strProp("Search topic or question")),
                    listOf("query")
                )
            )
            put(
                fn(
                    "compare_products",
                    "Prepare real Flipkart/Amazon/review comparison links and reference info without fabricating prices or ratings.",
                    JSONObject()
                        .put("query", strProp("Exact product/model query"))
                        .put("need", strProp("Owner's stated need or budget")),
                    listOf("query")
                )
            )
            put(
                fn(
                    "youtube_search",
                    "Search YouTube ONLY when the user explicitly asked for a video or YouTube search.",
                    JSONObject().put("query", strProp("Video search query")),
                    listOf("query")
                )
            )
            put(
                fn(
                    "prepare_social_draft",
                    "Save a YouTube or Instagram draft (title/caption/description/tags). Share only after explicit user_confirmed=true.",
                    JSONObject()
                        .put("platform", strProp("youtube or instagram"))
                        .put("title", strProp("Draft title or hook"))
                        .put("description", strProp("Caption or video description"))
                        .put("tags", strProp("Optional hashtags or keywords"))
                        .put("share_now", boolProp("True to open share sheet after confirmation"))
                        .put("user_confirmed", boolProp("True only after owner confirmed sharing")),
                    listOf("platform", "title", "description")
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
