package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.assistant.tools.BlockedApps
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

enum class AccessibilityStatus {
    OFF,
    ENABLED_NOT_BOUND,
    CONNECTED
}

/**
 * Real AccessibilityService powering inspect_screen, tap, type_text, scroll, and press_key.
 * Hardened for Android 13 and Vivo Funtouch OS:
 * - Lazy synchronized worker HandlerThread (no leak on reconnect, no idle thread burn)
 * - Proper onUnbind / onDestroy / onTrimMemory / onLowMemory cleanup
 * - Full IPC & exception guards so transient OS window errors never crash the service
 * - Accurate component-name & binding status monitoring (OFF vs ENABLED_NOT_BOUND vs CONNECTED)
 */
class JarvisAccessibilityService : AccessibilityService() {
    private val workerLock = Any()

    @Volatile
    private var workerThread: HandlerThread? = null

    @Volatile
    private var workerHandler: Handler? = null

    @Volatile
    private var lastSnapshot: ScreenSnapshot? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        runCatching {
            instance = this
            _isConnected.value = true
            lastEventReason = "connected"
            lastEventTimeMs = System.currentTimeMillis()
            Log.i(TAG, "Accessibility service connected")
        }.onFailure { err ->
            lastEventReason = "connect_error: ${err.javaClass.simpleName}"
            lastEventTimeMs = System.currentTimeMillis()
            Log.e(TAG, "Error during onServiceConnected", err)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen snapshots are pulled on demand so background events never drain battery
        // or trigger OEM background killers (e.g. Vivo Funtouch OS).
    }

    override fun onInterrupt() {
        lastEventReason = "interrupted"
        lastEventTimeMs = System.currentTimeMillis()
        Log.w(TAG, "Accessibility service interrupted by system")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.w(TAG, "Accessibility service unbound by system")
        lastEventReason = "unbound_by_os"
        lastEventTimeMs = System.currentTimeMillis()
        cleanupState()
        // Return false so Android only rebinds cleanly when enabled again.
        return false
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND || level >= TRIM_MEMORY_MODERATE) {
            lastSnapshot = null
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        lastSnapshot = null
    }

    override fun onDestroy() {
        Log.i(TAG, "Accessibility service destroyed")
        lastEventReason = "destroyed"
        lastEventTimeMs = System.currentTimeMillis()
        cleanupState()
        super.onDestroy()
    }

    private fun cleanupState() {
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        lastSnapshot = null
        synchronized(workerLock) {
            workerHandler?.removeCallbacksAndMessages(null)
            workerThread?.quitSafely()
            workerThread = null
            workerHandler = null
        }
    }

    private fun getOrCreateWorkerHandler(): Handler? {
        synchronized(workerLock) {
            val existing = workerHandler
            val thread = workerThread
            if (existing != null && thread != null && thread.isAlive) {
                return existing
            }
            workerThread?.quitSafely()
            return runCatching {
                val newThread = HandlerThread("JarvisA11yWorker").apply { start() }
                val newHandler = Handler(newThread.looper)
                workerThread = newThread
                workerHandler = newHandler
                newHandler
            }.getOrNull()
        }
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
            val root = runCatching { rootInActiveWindow }.getOrNull() ?: return@runOnWorker false
            val node = findNodeByBounds(root, target.bounds, depth = 0, isRoot = true)
                ?: return@runOnWorker false
            try {
                runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
                if (clearFirst) {
                    val clearArgs = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                    }
                    runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, clearArgs) }
                }
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                val ok = runCatching {
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }.getOrDefault(false)
                if (ok && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching {
                        node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    }
                }
                ok
            } finally {
                if (node !== root && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    runCatching { node.recycle() }
                }
            }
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
        val ok = runCatching { performGlobalAction(action) }.getOrDefault(false)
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
        val root = runCatching { rootInActiveWindow }.getOrNull()
        return ScreenInspector.buildSnapshot(
            root = root,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            keyboardOpen = keyboardOpen
        )
    }

    private fun findNodeByBounds(
        node: AccessibilityNodeInfo?,
        target: android.graphics.Rect,
        depth: Int,
        isRoot: Boolean
    ): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH) return null
        val r = android.graphics.Rect()
        runCatching { node.getBoundsInScreen(r) }
        val isMatch = r == target &&
            (runCatching { node.isEditable }.getOrDefault(false) ||
                runCatching { node.isClickable }.getOrDefault(false))
        if (isMatch) return node

        val count = runCatching { node.childCount }.getOrDefault(0)
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            val match = findNodeByBounds(child, target, depth + 1, isRoot = false)
            if (match != null) return match
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                runCatching { child.recycle() }
            }
        }
        return null
    }

    private suspend fun dispatchTap(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = runCatching {
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
                .build()
        }.getOrNull() ?: return false
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val handler = getOrCreateWorkerHandler()
        val started = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            }, handler)
        }.getOrDefault(false)
        if (!started) return false
        return withTimeoutOrNull(3000L) { deferred.await() } ?: false
    }

    private suspend fun <T> runOnWorker(block: () -> T): T? {
        val handler = getOrCreateWorkerHandler() ?: return null
        val deferred = CompletableDeferred<T>()
        val posted = handler.post {
            runCatching { block() }
                .onSuccess { deferred.complete(it) }
                .onFailure { err ->
                    Log.w(TAG, "Worker task failed: ${err.javaClass.simpleName}")
                    deferred.cancel()
                }
        }
        if (!posted) return null
        return withTimeoutOrNull(4000L) { deferred.await() }
    }

    companion object {
        private const val TAG = "JarvisA11y"
        private const val MAX_DEPTH = 30

        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        @Volatile
        var lastEventReason: String = "never_connected"
            private set

        @Volatile
        var lastEventTimeMs: Long = 0L
            private set

        fun isEnabledInSettings(context: Context): Boolean {
            return runCatching {
                val masterOn = Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0
                ) == 1
                if (!masterOn) return@runCatching false

                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return@runCatching false

                val expected = ComponentName(
                    context.packageName,
                    JarvisAccessibilityService::class.java.name
                )
                matchesEnabledList(enabled, expected)
            }.getOrDefault(false)
        }

        fun matchesEnabledList(rawList: String?, expected: ComponentName): Boolean {
            if (rawList.isNullOrBlank()) return false
            val splitter = TextUtils.SimpleStringSplitter(':').apply { setString(rawList) }
            while (splitter.hasNext()) {
                val token = splitter.next()
                val parsed = ComponentName.unflattenFromString(token)
                if (parsed == expected) return true
                if (token.equals(expected.flattenToString(), ignoreCase = true) ||
                    token.equals(expected.flattenToShortString(), ignoreCase = true)
                ) {
                    return true
                }
            }
            return false
        }

        fun getStatus(context: Context): AccessibilityStatus {
            val enabledInSettings = isEnabledInSettings(context)
            return when {
                enabledInSettings && instance != null -> AccessibilityStatus.CONNECTED
                enabledInSettings -> AccessibilityStatus.ENABLED_NOT_BOUND
                else -> AccessibilityStatus.OFF
            }
        }

        fun isEnabled(context: Context): Boolean = getStatus(context) == AccessibilityStatus.CONNECTED
    }
}
