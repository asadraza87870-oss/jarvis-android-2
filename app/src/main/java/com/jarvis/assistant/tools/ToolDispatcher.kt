package com.jarvis.assistant.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.view.KeyEvent
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.data.MemoryStore
import com.jarvis.assistant.data.MemoryWriteResult
import com.jarvis.assistant.live.LiveToolCall
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.wake.SpeakerProfileManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Executes all Master PDF + Upgrade Addendum tools with real Android APIs/intents,
 * 25-step budget, 3-repeat stuck detection, timeout protection, and safety enforcement.
 */
class ToolDispatcher(
    private val context: Context,
    private val memoryStore: MemoryStore,
    private val speakerManager: SpeakerProfileManager,
    private val taskPlanManager: TaskPlanManager,
    private val socialIntegration: SocialIntegration,
    private val onVoiceChangeRequested: (JarvisVoice) -> Unit,
    private val onTaskDone: (String) -> Unit
) {
    private val cancelled = AtomicBoolean(false)
    private val stepCount = AtomicInteger(0)
    private var lastActionKey: String = ""
    private var repeatCount: Int = 0

    fun resetTaskCounters() {
        cancelled.set(false)
        stepCount.set(0)
        lastActionKey = ""
        repeatCount = 0
    }

    fun cancelActiveTask() {
        cancelled.set(true)
    }

    suspend fun dispatch(call: LiveToolCall): JSONObject {
        if (cancelled.get()) {
            return err("cancelled", "task stopped by user").also { ToolAuditLog.record(call.name, false) }
        }
        val step = stepCount.incrementAndGet()
        if (step > MAX_STEPS) {
            return err("step_limit", "reached $MAX_STEPS step limit").also { ToolAuditLog.record(call.name, false) }
        }
        val actionKey = "${call.name}:${call.args}"
        if (call.name in SCREEN_TOOLS) {
            if (actionKey == lastActionKey) {
                repeatCount++
                if (repeatCount >= 3) {
                    return err("stuck", "same action repeated 3 times").also { ToolAuditLog.record(call.name, false) }
                }
            } else {
                lastActionKey = actionKey
                repeatCount = 1
            }
        }

        val timeoutMs = if (call.name in NETWORK_TOOLS) NETWORK_TIMEOUT_MS else TOOL_TIMEOUT_MS
        val result = withTimeoutOrNull(timeoutMs) {
            runCatching { executeTool(call.name, call.args) }
                .getOrElse { err("tool_error", it.message ?: "failed") }
        } ?: err("timeout", "tool timed out")

        ToolAuditLog.record(call.name, result.optBoolean("ok", false))
        return result
    }

    private suspend fun executeTool(name: String, args: JSONObject): JSONObject {
        return when (name) {
            "inspect_screen" -> handleInspectScreen()
            "tap" -> handleTap(args)
            "type_text" -> handleTypeText(args)
            "scroll" -> handleScroll(args)
            "press_key" -> handlePressKey(args)
            "wait" -> {
                val ms = args.optLong("ms", 500L).coerceIn(100L, 3000L)
                delay(ms)
                JarvisAccessibilityService.instance?.inspectScreen()?.toToolJson(ok = true)
                    ?: JSONObject().put("ok", true).put("waited_ms", ms)
            }
            "open_app" -> handleOpenApp(args)
            "open_url" -> handleOpenUrl(args)
            "media_control" -> handleMediaControl(args)
            "set_volume" -> handleSetVolume(args)
            "set_flashlight" -> handleFlashlight(args)
            "set_alarm" -> handleSetAlarm(args)
            "set_timer" -> handleSetTimer(args)
            "call_contact" -> handleCallContact(args)
            "set_voice" -> handleSetVoice(args)
            "task_done" -> {
                val summary = args.optString("summary", "done")
                onTaskDone(summary)
                resetTaskCounters()
                JSONObject().put("ok", true).put("summary", summary)
            }
            // Addendum Stage 2-7 tools
            "remember_fact" -> handleRememberFact(args)
            "recall_memories" -> handleRecallMemories(args)
            "update_memory" -> handleUpdateMemory(args)
            "delete_memory" -> {
                val ok = memoryStore.delete(args.optString("id"))
                JSONObject().put("ok", ok).put("error", if (ok) JSONObject.NULL else "not_found")
            }
            "get_active_speaker" -> JSONObject()
                .put("ok", true)
                .put("active_speaker", speakerManager.activeSpeaker.value ?: MemoryStore.OWNER_SPEAKER)
                .put("confident", speakerManager.activeSpeaker.value != null)
                .put("guest_mode", memoryStore.guestMode.value)
            "set_guest_mode" -> {
                val enabled = args.optBoolean("enabled", true)
                memoryStore.setGuestMode(enabled)
                JSONObject().put("ok", true).put("guest_mode", enabled)
            }
            "create_task_plan" -> handleCreateTaskPlan(args)
            "update_task_step" -> handleUpdateTaskStep(args)
            "get_task_status" -> handleGetTaskStatus()
            "get_device_status" -> DeviceDiagnostics.readStatus(context).toJson()
            "analyze_storage" -> DeviceDiagnostics.analyzeStorage(context).toJson()
            "web_research" -> WebResearchTool.searchKnowledge(args.optString("query"))
            "compare_products" -> WebResearchTool.prepareProductComparison(
                args.optString("query"),
                args.optString("need")
            )
            "youtube_search" -> socialIntegration.openYouTubeSearch(args.optString("query"))
            "prepare_social_draft" -> handlePrepareSocialDraft(args)
            else -> err("unknown_tool", "unsupported tool $name")
        }
    }

    private fun handleRememberFact(args: JSONObject): JSONObject {
        val speaker = activeMemoryOwner()
        return when (val res = memoryStore.remember(
            topic = args.optString("topic"),
            content = args.optString("content"),
            speaker = speaker,
            isPrivate = args.optBoolean("is_private", false)
        )) {
            is MemoryWriteResult.Saved -> JSONObject()
                .put("ok", true)
                .put("id", res.entry.id)
                .put("speaker", res.entry.speaker)
                .put("topic", res.entry.topic)
            is MemoryWriteResult.Rejected -> err("rejected", res.reason)
        }
    }

    private fun handleRecallMemories(args: JSONObject): JSONObject {
        val speaker = activeMemoryOwner()
        val allowPrivate = !memoryStore.guestMode.value && memoryStore.privateUnlocked.value
        val items = memoryStore.recall(args.optString("query"), speaker, allowPrivate)
        val arr = JSONArray()
        for (e in items.take(20)) {
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("topic", e.topic)
                    .put("content", e.content)
                    .put("is_private", e.isPrivate)
                    .put("updated_at_ms", e.updatedAtMs)
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("speaker", speaker)
            .put("guest_mode", memoryStore.guestMode.value)
            .put("private_unlocked", allowPrivate)
            .put("memories", arr)
    }

    private fun handleUpdateMemory(args: JSONObject): JSONObject {
        return when (val res = memoryStore.update(args.optString("id"), args.optString("content"))) {
            is MemoryWriteResult.Saved -> JSONObject().put("ok", true).put("id", res.entry.id)
            is MemoryWriteResult.Rejected -> err("rejected", res.reason)
        }
    }

    private fun handleCreateTaskPlan(args: JSONObject): JSONObject {
        val steps = args.optString("steps_csv").split(";").map { it.trim() }.filter { it.isNotEmpty() }
        if (steps.isEmpty()) return err("missing_steps", "provide semicolon-separated steps")
        val perms = args.optString("permissions_needed").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val opts = args.optString("options_csv").split(";").map { it.trim() }.filter { it.isNotEmpty() }
        val plan = taskPlanManager.createPlan(
            title = args.optString("title"),
            stepDescriptions = steps,
            permissionsNeeded = perms,
            optionsOffered = opts,
            recommendedOption = args.optString("recommended_option")
        )
        return JSONObject()
            .put("ok", true)
            .put("task_id", plan.id)
            .put("state", plan.state.label)
            .put("step_count", plan.steps.size)
    }

    private fun handleUpdateTaskStep(args: JSONObject): JSONObject {
        val stateArg = args.optString("state").trim().uppercase().replace(' ', '_')
        val requestedState = TaskState.entries.firstOrNull { it.name == stateArg }
        val res = taskPlanManager.updateStep(
            taskId = args.optString("task_id"),
            stepIndex = args.optInt("step_index", -1),
            markDone = args.optBoolean("done", false),
            evidence = args.optString("evidence"),
            newState = requestedState
        )
        return res.fold(
            onSuccess = { plan ->
                JSONObject()
                    .put("ok", true)
                    .put("task_id", plan.id)
                    .put("state", plan.state.label)
                    .put("next_step", plan.nextPendingStep()?.description ?: "none")
            },
            onFailure = { err("update_failed", it.message ?: "could not update step") }
        )
    }

    private fun handleGetTaskStatus(): JSONObject {
        val arr = JSONArray()
        for (t in taskPlanManager.tasks.value.take(10)) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("state", t.state.label)
                    .put("done_steps", t.steps.count { it.done })
                    .put("total_steps", t.steps.size)
                    .put("next_step", t.nextPendingStep()?.description ?: "")
            )
        }
        return JSONObject().put("ok", true).put("tasks", arr)
    }

    private fun handlePrepareSocialDraft(args: JSONObject): JSONObject {
        val shareNow = args.optBoolean("share_now", false)
        val confirmed = args.optBoolean("user_confirmed", false)
        val draft = socialIntegration.saveDraft(
            platform = args.optString("platform", "youtube"),
            title = args.optString("title"),
            description = args.optString("description"),
            tags = args.optString("tags")
        )
        if (shareNow) {
            if (!confirmed) {
                return JSONObject()
                    .put("ok", false)
                    .put("error", "needs_confirmation")
                    .put("draft_id", draft.id)
                    .put("hint", "Draft saved. Ask owner for confirmation before sharing.")
            }
            val shared = socialIntegration.shareDraft(draft)
            return JSONObject().put("ok", shared).put("draft_id", draft.id).put("shared", shared)
        }
        return JSONObject().put("ok", true).put("draft_id", draft.id).put("saved", true)
    }

    private fun activeMemoryOwner(): String {
        if (memoryStore.guestMode.value) return MemoryStore.GUEST_SPEAKER
        return speakerManager.activeSpeaker.value ?: MemoryStore.OWNER_SPEAKER
    }

    private suspend fun handleInspectScreen(): JSONObject {
        val svc = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "enable phone control in settings")
        val snap = svc.inspectScreen() ?: return err("no_screen", "screen unavailable")
        if (BlockedApps.isBlockedApp(snap.packageName)) return err("blocked_app", "sensitive app blocked")
        return snap.toToolJson(ok = true)
    }

    private suspend fun handleTap(args: JSONObject): JSONObject {
        val svc = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "enable phone control in settings")
        val (ok, error, snap) = svc.tapElement(
            number = args.optInt("number", -1),
            expectedLabel = args.optString("label"),
            mode = args.optString("mode", "click"),
            userConfirmed = args.optBoolean("user_confirmed", false)
        )
        return snap?.toToolJson(ok = ok, error = error) ?: err(error ?: "tap_failed", "tap failed")
    }

    private suspend fun handleTypeText(args: JSONObject): JSONObject {
        val svc = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "enable phone control in settings")
        val (ok, error, snap) = svc.typeText(
            number = args.optInt("number", -1),
            expectedLabel = args.optString("label"),
            text = args.optString("text"),
            submit = args.optBoolean("submit", false),
            clearFirst = args.optBoolean("clear_first", false)
        )
        return snap?.toToolJson(ok = ok, error = error) ?: err(error ?: "type_failed", "type failed")
    }

    private suspend fun handleScroll(args: JSONObject): JSONObject {
        val svc = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "enable phone control in settings")
        val (ok, error, snap) = svc.scrollScreen(
            direction = args.optString("direction", "down"),
            amount = args.optString("amount", "medium")
        )
        return snap?.toToolJson(ok = ok, error = error) ?: err(error ?: "scroll_failed", "scroll failed")
    }

    private suspend fun handlePressKey(args: JSONObject): JSONObject {
        val svc = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "enable phone control in settings")
        val (ok, snap) = svc.pressGlobalKey(args.optString("key"))
        return snap?.toToolJson(ok = ok, error = if (ok) null else "invalid_key")
            ?: JSONObject().put("ok", ok)
    }

    private fun handleOpenApp(args: JSONObject): JSONObject {
        val query = args.optString("app_name").trim()
        if (query.isEmpty()) return err("missing_app", "app name empty")
        if (BlockedApps.isBlockedApp(query, query)) return err("blocked_app", "sensitive app blocked")
        val pm = context.packageManager
        val direct = pm.getLaunchIntentForPackage(query)
        if (direct != null) {
            direct.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(direct)
            return JSONObject().put("ok", true).put("package", query)
        }
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val hit = pm.queryIntentActivities(launcherIntent, 0).firstOrNull {
            val label = it.loadLabel(pm).toString()
            label.equals(query, ignoreCase = true) || label.contains(query, ignoreCase = true)
        } ?: return err("not_found", "app not found: $query")
        val pkg = hit.activityInfo.packageName
        if (BlockedApps.isBlockedApp(pkg, query)) return err("blocked_app", "sensitive app blocked")
        val launch = pm.getLaunchIntentForPackage(pkg) ?: return err("cannot_launch", "cannot open $query")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return JSONObject().put("ok", true).put("package", pkg)
    }

    private fun handleOpenUrl(args: JSONObject): JSONObject {
        val raw = args.optString("url").trim()
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "http" && scheme != "https")) {
            return err("invalid_url", "only http/https URLs allowed")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("url", raw)
        }.getOrElse { err("open_failed", "no browser available") }
    }

    private fun handleMediaControl(args: JSONObject): JSONObject {
        val keyCode = when (args.optString("action").lowercase()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return err("invalid_action", "unsupported media action")
        }
        val am = context.getSystemService(AudioManager::class.java)
            ?: return err("audio_unavailable", "audio manager unavailable")
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return JSONObject().put("ok", true).put("action", args.optString("action"))
    }

    private fun handleSetVolume(args: JSONObject): JSONObject {
        val am = context.getSystemService(AudioManager::class.java)
            ?: return err("audio_unavailable", "audio manager unavailable")
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        when {
            args.has("percent") -> {
                val pct = args.optInt("percent", 50).coerceIn(0, 100)
                val target = ((pct / 100f) * max).roundToInt().coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
            else -> when (args.optString("direction").lowercase()) {
                "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                "mute" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                "max" -> am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
                else -> return err("invalid_args", "provide percent or direction")
            }
        }
        val actual = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val actualPct = ((actual.toFloat() / max) * 100f).roundToInt()
        return JSONObject()
            .put("ok", true)
            .put("volume_level", actual)
            .put("volume_max", max)
            .put("volume_percent", actualPct)
    }

    private fun handleFlashlight(args: JSONObject): JSONObject {
        val turnOn = args.optBoolean("on", false)
        val cm = context.getSystemService(CameraManager::class.java)
            ?: return err("no_camera", "camera manager unavailable")
        return runCatching {
            val torchId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return err("no_flash", "no flashlight available")
            cm.setTorchMode(torchId, turnOn)
            JSONObject().put("ok", true).put("on", turnOn)
        }.getOrElse { err("flash_failed", it.message ?: "torch error") }
    }

    private fun handleSetAlarm(args: JSONObject): JSONObject {
        val hour = args.optInt("hour", -1)
        val minute = args.optInt("minute", -1)
        if (hour !in 0..23 || minute !in 0..59) {
            return err("invalid_time", "hour 0..23 and minute 0..59 required")
        }
        val label = args.optString("label", "")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("handed_off_to_clock", true)
                .put("hour", hour).put("minute", minute)
        }.getOrElse { err("clock_unavailable", "clock app could not handle alarm") }
    }

    private fun handleSetTimer(args: JSONObject): JSONObject {
        val seconds = args.optInt("seconds", -1)
        if (seconds <= 0) return err("invalid_duration", "seconds must be positive")
        val label = args.optString("label", "")
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("handed_off_to_clock", true)
                .put("seconds", seconds)
        }.getOrElse { err("clock_unavailable", "clock app could not handle timer") }
    }

    @SuppressLint("MissingPermission")
    private suspend fun handleCallContact(args: JSONObject): JSONObject {
        val query = args.optString("name").trim()
        val confirmed = args.optBoolean("user_confirmed", false)
        if (query.isEmpty()) return err("missing_contact", "contact name required")
        if (!confirmed) return err("needs_confirmation", "confirm call before placing it")
        val granted = PermissionProxyActivity.requestPermissions(
            context,
            arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
        )
        if (!granted) return err("permission_denied", "contacts or call permission denied")
        val number = if (query.any { it.isDigit() } && query.count { it.isDigit() } >= 7) {
            query
        } else {
            resolveContactNumber(query) ?: return err("not_found", "contact not found: $query")
        }
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            JSONObject().put("ok", true).put("calling", query)
        }.getOrElse { err("call_failed", "could not start call") }
    }

    private fun resolveContactNumber(name: String): String? {
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"),
            null
        ) ?: return null
        cursor.use {
            if (it.moveToFirst()) return it.getString(1)
        }
        return null
    }

    private fun handleSetVoice(args: JSONObject): JSONObject {
        val voice = JarvisVoice.fromName(args.optString("name"))
            ?: return err("invalid_voice", "choose Aoede, Charon, Kore, Fenrir, Puck, Leda, Orus, or Zephyr")
        onVoiceChangeRequested(voice)
        return JSONObject().put("ok", true).put("voice", voice.apiName)
    }

    private fun err(code: String, hint: String) = JSONObject()
        .put("ok", false)
        .put("error", code)
        .put("hint", hint)

    companion object {
        private const val MAX_STEPS = 25
        private const val TOOL_TIMEOUT_MS = 5_000L
        private const val NETWORK_TIMEOUT_MS = 12_000L
        private val SCREEN_TOOLS = setOf("tap", "type_text", "scroll", "press_key")
        private val NETWORK_TOOLS = setOf("web_research", "compare_products")
    }
}
