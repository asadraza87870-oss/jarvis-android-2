package com.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.live.JarvisController
import com.jarvis.assistant.ui.home.HomeScreen
import com.jarvis.assistant.ui.settings.ActionLink
import com.jarvis.assistant.ui.settings.SettingsScreen
import com.jarvis.assistant.ui.theme.JarvisTheme
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = JarvisController.getInstance(applicationContext)

        setContent {
            val isDark by controller.preferences.isDarkTheme.collectAsStateWithLifecycle()
            val selectedVoice by controller.preferences.selectedVoice.collectAsStateWithLifecycle()
            val wakeWordEnabled by controller.preferences.wakeWordEnabled.collectAsStateWithLifecycle()
            val maskedApiKey by controller.apiKeyStore.maskedFlow.collectAsStateWithLifecycle()
            val orbState by controller.orbState.collectAsStateWithLifecycle()
            val audioLevel by controller.audioLevel.collectAsStateWithLifecycle()
            val statusOverride by controller.statusOverride.collectAsStateWithLifecycle()
            val transientError by controller.transientError.collectAsStateWithLifecycle()
            val wakeStatus by controller.wakeWordEngine.status.collectAsStateWithLifecycle()

            var showSettings by remember { mutableStateOf(false) }
            var showBatteryDialog by remember { mutableStateOf(false) }
            var startLiveAfterPermission by remember { mutableStateOf(false) }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
                    controller.hasRecordAudioPermission()
                if (micGranted) {
                    if (startLiveAfterPermission) {
                        startLiveAfterPermission = false
                        controller.startLiveSession(playChime = true)
                    } else {
                        controller.ensureBackgroundWakeWordRunning()
                    }
                    maybeShowBatteryDialog(controller) { showBatteryDialog = true }
                } else {
                    startLiveAfterPermission = false
                    controller.showTransientError("microphone permission needed")
                }
            }

            // Start offline Vosk background wake listening automatically once mic permission is granted.
            LaunchedEffect(wakeWordEnabled) {
                if (wakeWordEnabled && controller.hasRecordAudioPermission()) {
                    controller.ensureBackgroundWakeWordRunning()
                    maybeShowBatteryDialog(controller) { showBatteryDialog = true }
                }
            }

            JarvisTheme(darkTheme = isDark) {
                AnimatedContent(
                    targetState = showSettings,
                    transitionSpec = {
                        fadeIn(tween(220)) togetherWith fadeOut(tween(180))
                    },
                    label = "root_nav"
                ) { inSettings ->
                    if (!inSettings) {
                        HomeScreen(
                            orbState = orbState,
                            audioLevel = audioLevel,
                            hasApiKey = maskedApiKey != "not set",
                            statusOverride = statusOverride,
                            transientError = transientError,
                            wakeStatus = wakeStatus,
                            onOrbClick = {
                                if (controller.sessionActive.value) {
                                    controller.stopSessionAndCancelTools(resumeWakeWord = true)
                                } else {
                                    val needed = buildList {
                                        if (!controller.hasRecordAudioPermission()) {
                                            add(Manifest.permission.RECORD_AUDIO)
                                        }
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            ContextCompat.checkSelfPermission(
                                                this@MainActivity,
                                                Manifest.permission.POST_NOTIFICATIONS
                                            ) != PackageManager.PERMISSION_GRANTED
                                        ) {
                                            add(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                    if (needed.isNotEmpty()) {
                                        startLiveAfterPermission = true
                                        permissionLauncher.launch(needed.toTypedArray())
                                    } else {
                                        controller.startLiveSession(playChime = true)
                                    }
                                }
                            },
                            onOpenSettings = { showSettings = true }
                        )
                    } else {
                        SettingsScreen(
                            maskedApiKey = maskedApiKey,
                            rawApiKeyProvider = { controller.apiKeyStore.get().orEmpty() },
                            selectedVoice = selectedVoice,
                            wakeWordEnabled = wakeWordEnabled,
                            wakeModelBundled = controller.wakeWordEngine.isModelBundled,
                            isDarkTheme = isDark,
                            previewPlayer = controller.voicePreviewPlayer,
                            onSaveApiKey = { controller.apiKeyStore.save(it) },
                            onClearApiKey = { controller.apiKeyStore.clear() },
                            onSelectVoice = { controller.preferences.setVoice(it) },
                            onToggleWakeWord = { enabled ->
                                if (enabled && !controller.hasRecordAudioPermission()) {
                                    controller.preferences.setWakeWordEnabled(true)
                                    startLiveAfterPermission = false
                                    val perms = buildList {
                                        add(Manifest.permission.RECORD_AUDIO)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            add(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                    permissionLauncher.launch(perms.toTypedArray())
                                } else {
                                    controller.setWakeWordEnabled(enabled)
                                }
                            },
                            onToggleTheme = { controller.preferences.setDarkTheme(it) },
                            onClose = { showSettings = false }
                        )
                    }
                }

                if (showBatteryDialog) {
                    val palette = LocalJarvisPalette.current
                    Dialog(onDismissRequest = { showBatteryDialog = false }) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(palette.background)
                                .border(1.dp, palette.hairline)
                                .padding(24.dp)
                        ) {
                            Text(
                                text = "background listening",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.foreground
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "allow jarvis to ignore battery optimization so offline wake word stays active when the screen is off.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.secondary
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                ActionLink(label = "skip", testTag = "battery_skip_button") {
                                    showBatteryDialog = false
                                }
                                ActionLink(
                                    label = "open settings",
                                    testTag = "battery_open_button",
                                    emphasized = true
                                ) {
                                    showBatteryDialog = false
                                    runCatching {
                                        startActivity(
                                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun maybeShowBatteryDialog(
        controller: JarvisController,
        onShow: () -> Unit
    ) {
        if (controller.preferences.hasShownBatteryPrompt()) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            controller.preferences.markBatteryPromptShown()
            onShow()
        }
    }
}
