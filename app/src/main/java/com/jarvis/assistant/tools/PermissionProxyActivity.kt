package com.jarvis.assistant.tools

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Translucent helper activity used only when a tool needs a runtime permission (contacts/call)
 * while the user is interacting by voice outside MainActivity.
 */
class PermissionProxyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val perms = intent.getStringArrayExtra(EXTRA_PERMISSIONS)
        if (perms.isNullOrEmpty()) {
            completeAndFinish(false)
            return
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            completeAndFinish(true)
            return
        }
        ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        completeAndFinish(granted)
    }

    private fun completeAndFinish(granted: Boolean) {
        pendingDeferred?.complete(granted)
        pendingDeferred = null
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val EXTRA_PERMISSIONS = "permissions"
        private const val REQUEST_CODE = 7412
        private var pendingDeferred: CompletableDeferred<Boolean>? = null

        suspend fun requestPermissions(
            context: Context,
            permissions: Array<String>,
            timeoutMs: Long = 20_000L
        ): Boolean {
            val allGranted = permissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
            if (allGranted) return true

            val deferred = CompletableDeferred<Boolean>()
            pendingDeferred?.complete(false)
            pendingDeferred = deferred

            val intent = Intent(context, PermissionProxyActivity::class.java).apply {
                putExtra(EXTRA_PERMISSIONS, permissions)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            runCatching { context.startActivity(intent) }.onFailure {
                deferred.complete(false)
                pendingDeferred = null
                return false
            }
            return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
        }
    }
}
