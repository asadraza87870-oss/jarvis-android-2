package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.assistant.tools.BlockedApps
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Real AccessibilityService powering inspect_screen, tap, type_text, scroll, and press_key.
 * Always enforces BlockedApps and checks stale-screen signatures before acting.
 */
class JarvisAccessibilityService : AccessibilityService() {
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    @Volatile
    private var lastSnapshot: ScreenSnapshot? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        workerThread = HandlerThread("JarvisA11yWorker").apply { start() }
        workerHandler = Handler(workerThread!!.looper)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen snapshots are pulled on demand so background events never waste battery.
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        super.onDestroy()
    }

    suspend fun inspectScreen(): ScreenSnapshot? = runOnWorker {
        val snap = captureNow()
        lastSnapshot = snap
        snap
    }

    suspend fun tapElement(
        number: Int,
        expectedLabel: String,
        mode: String = "click",
        userConfirmed: Boolean = false
    ): Triple<Boolean, String?, ScreenSnapshot?> {
        val before = lastSnapshot ?: inspectScreen() ?: return Triple(false, "no_screen", null)
        if (BlockedApps.isBlockedApp(before.packageName)) {
            return Triple(false, "blocked_app", before)
        }
        val current = inspectScreen() ?: return Triple(false, "no_screen", null)
        if (current.signature != before.signature) {
            return Triple(false, "stale_screen", current)
        }
        val target = current.elements.firstOrNull { it.number == number }
            ?: return Triple(false, "element_not_found", current)
        if (!target.label.equals(expectedLabel.trim(), ignoreCase = true)) {
            return Triple(false, "label_mismatch", current)
        }
        if (BlockedApps.isSensitiveField(target.label, target.isPassword)) {
            return Triple(false, "blocked_text", current)
        }
        if (BlockedApps.requiresConfirmation(target.label) && !userConfirmed) {
            return Triple(false, "needs_confirmation", current)
        }

        val cx = target.bounds.exactCenterX()
        val cy = target.bounds.exactCenterY()
        val duration = if (mode.equals("long_click", ignoreCase = true)) 600L else 60L
        val dispatched = dispatchTap(cx, cy, duration)
        if (!dispatched) return Triple(false, "gesture_failed", current)
        val after = awaitSettledScreen(before.signature)
        return Triple(true, null, after)
    }

    suspend fun typeText(
        number: Int,
        expectedLabel: String,
        text: String,
        submit: Boolean = false,
        clearFirst: Boolean = false
    ): Triple<Boolean, String?, ScreenSnapshot?> {
        val before = lastSnapshot ?: inspectScreen() ?: return Triple(false, "no_screen", null)
        if (BlockedApps.isBlockedApp(before.packageName)) {
            return Triple(false, "blocked_app", before)
        }
        if (BlockedApps.containsCardNumber(text)) {
            return Triple(false, "blocked_text", before)
        }
        val current = inspectScreen() ?: return Triple(false, "no_screen", null)
        if (current.signature != before.signature) {
            return Triple(false, "stale_screen", current)
        }
        val target = current.elements.firstOrNull { it.number == number }
            ?: return Triple(false, "element_not_found", current)
        if (!target.label.equals(expectedLabel.trim(), ignoreCase = true)) {
            return Triple(false, "label_mismatch", current)
        }
        if (BlockedApps.isSensitiveField(target.label, target.isPassword)) {
            return Triple(false, "blocked_text", current)
        }

        val typed = runOnWorker {
            val node = findNodeByBounds(rootInActiveWindow, target.bounds) ?: return@runOnWorker false
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (clearFirst) {
                val clearArgs = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, clearArgs)
            }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (ok && submit && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
            ok
        } ?: false

        if (!typed) return Triple(false, "type_failed", current)
        val after = awaitSettledScreen(before.signature)
        return Triple(true, null, after)
    }

    suspend fun scrollScreen(direction: String, amount: String = "medium"): Triple<Boolean, String?, ScreenSnapshot?> {
        val before = inspectScreen() ?: return Triple(false, "no_screen", null)
        if (BlockedApps.isBlockedApp(before.packageName)) {
            return Triple(false, "blocked_app", before)
        }
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val fraction = when (amount.lowercase()) {
            "small" -> 0.25f
            "large" -> 0.65f
            else -> 0.45f
        }
        val cx = w / 2f
        val cy = h / 2f
        val (sx, sy, ex, ey) = when (direction.lowercase()) {
            "down" -> listOf(cx, cy + h * fraction / 2f, cx, cy - h * fraction / 2f)
            "up" -> listOf(cx, cy - h * fraction / 2f, cx, cy + h * fraction / 2f)
            "left" -> listOf(cx - w * fraction / 2f, cy, cx + w * fraction / 2f, cy)
            "right" -> listOf(cx + w * fraction / 2f, cy, cx - w * fraction / 2f, cy)
            else -> return Triple(false, "invalid_direction", before)
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()
        val ok = dispatchGestureAwait(gesture)
        if (!ok) return Triple(false, "scroll_failed", before)
        val after = awaitSettledScreen(before.signature)
        return Triple(true, null, after)
    }

    suspend fun pressGlobalKey(key: String): Pair<Boolean, ScreenSnapshot?> {
        val action = when (key.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            else -> return false to lastSnapshot
        }
        val before = lastSnapshot?.signature.orEmpty()
        val ok = performGlobalAction(action)
        val after = if (ok) awaitSettledScreen(before) else lastSnapshot
        return ok to after
    }

    suspend fun awaitSettledScreen(previousSignature: String): ScreenSnapshot? {
        delay(300L)
        var lastSig = ""
        var stableMs = 0L
        var elapsed = 0L
        var latest: ScreenSnapshot? = null
        while (elapsed < 1500L) {
            val snap = inspectScreen() ?: break
            latest = snap
            if (!snap.loading && snap.signature == lastSig && snap.signature != previousSignature) {
                stableMs += 100L
                if (stableMs >= 250L) break
            } else {
                lastSig = snap.signature
                stableMs = 0L
            }
            delay(100L)
            elapsed += 100L
        }
        return latest
    }

    private fun captureNow(): ScreenSnapshot {
        val metrics = resources.displayMetrics
        val keyboardOpen = runCatching {
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        }.getOrDefault(false)
        return ScreenInspector.buildSnapshot(
            root = rootInActiveWindow,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            keyboardOpen = keyboardOpen
        )
    }

    private fun findNodeByBounds(node: AccessibilityNodeInfo?, target: android.graphics.Rect): AccessibilityNodeInfo? {
        if (node == null) return null
        val r = android.graphics.Rect()
        node.getBoundsInScreen(r)
        if (r == target && (node.isEditable || node.isClickable)) return node
        for (i in 0 until node.childCount) {
            val match = findNodeByBounds(node.getChild(i), target)
            if (match != null) return match
        }
        return null
    }

    private suspend fun dispatchTap(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val started = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                deferred.complete(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                deferred.complete(false)
            }
        }, workerHandler)
        if (!started) return false
        return withTimeoutOrNull(3000L) { deferred.await() } ?: false
    }

    private suspend fun <T> runOnWorker(block: () -> T): T? {
        val handler = workerHandler ?: return null
        val deferred = CompletableDeferred<T>()
        handler.post {
            runCatching { block() }
                .onSuccess { deferred.complete(it) }
                .onFailure { deferred.cancel() }
        }
        return withTimeoutOrNull(4000L) { deferred.await() }
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val target = "${context.packageName}/${JarvisAccessibilityService::class.java.name}"
            val splitter = TextUtils.SimpleStringSplitter(':').apply { setString(enabled) }
            while (splitter.hasNext()) {
                if (splitter.next().equals(target, ignoreCase = true)) return true
            }
            return false
        }
    }
}
