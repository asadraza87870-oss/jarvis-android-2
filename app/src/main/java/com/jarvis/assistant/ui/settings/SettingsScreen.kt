package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.live.JarvisController
import com.jarvis.assistant.service.AccessibilityStatus
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

private enum class SettingsDestination {
    MAIN, API_KEY, VOICE, ACCESSIBILITY, MEMORY, VOICE_ID, TASKS, DEVICE_STORAGE, SOCIAL
}

@Composable
fun SettingsScreen(
    controller: JarvisController,
    maskedApiKey: String,
    selectedVoice: JarvisVoice,
    wakeWordEnabled: Boolean,
    wakeModelBundled: Boolean,
    isDarkTheme: Boolean,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onSelectVoice: (JarvisVoice) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var destination by remember { mutableStateOf(SettingsDestination.MAIN) }
    val serviceConnected by JarvisAccessibilityService.isConnected.collectAsStateWithLifecycle()
    var accessibilityStatus by remember { mutableStateOf(JarvisAccessibilityService.getStatus(context)) }
    val activeSpeaker by controller.speakerManager.activeSpeaker.collectAsStateWithLifecycle()
    val memoryCount by controller.memoryStore.entries.collectAsStateWithLifecycle()
    val guestMode by controller.memoryStore.guestMode.collectAsStateWithLifecycle()
    val taskCount by controller.taskPlanManager.tasks.collectAsStateWithLifecycle()
    val profileCount by controller.speakerManager.profiles.collectAsStateWithLifecycle()
    val draftCount by controller.socialIntegration.drafts.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner, serviceConnected) {
        accessibilityStatus = JarvisAccessibilityService.getStatus(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityStatus = JarvisAccessibilityService.getStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AnimatedContent(
        targetState = destination,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
        label = "settings_nav"
    ) { dest ->
        when (dest) {
            SettingsDestination.MAIN -> {
                BackHandler(onBack = onClose)
                SettingsMainList(
                    maskedApiKey = maskedApiKey,
                    selectedVoice = selectedVoice,
                    wakeWordEnabled = wakeWordEnabled,
                    wakeModelBundled = wakeModelBundled,
                    isDarkTheme = isDarkTheme,
                    accessibilityStatus = accessibilityStatus,
                    memorySummary = if (guestMode) "guest" else "${memoryCount.size}",
                    voiceIdSummary = activeSpeaker ?: "${profileCount.size} enrolled",
                    taskSummary = "${taskCount.size}",
                    draftSummary = "${draftCount.size} drafts",
                    onNavigate = { destination = it },
                    onWakeToggle = { onToggleWakeWord(!wakeWordEnabled) },
                    onThemeToggle = { onToggleTheme(!isDarkTheme) },
                    onBack = onClose
                )
            }
            SettingsDestination.API_KEY -> ApiKeyEntryScreen(
                initialKey = remember { controller.apiKeyStore.get().orEmpty() },
                currentVoice = selectedVoice,
                onSave = {
                    onSaveApiKey(it)
                    destination = SettingsDestination.MAIN
                },
                onClear = onClearApiKey,
                onCancel = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.VOICE -> VoicePickerScreen(
                selectedVoice = selectedVoice,
                apiKey = remember { controller.apiKeyStore.get().orEmpty() },
                previewPlayer = controller.voicePreviewPlayer,
                onSelectVoice = onSelectVoice,
                onBack = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.ACCESSIBILITY -> AccessibilityExplainerScreen(
                status = accessibilityStatus,
                onBack = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.MEMORY -> MemoryScreen(
                memoryStore = controller.memoryStore,
                activeSpeaker = activeSpeaker,
                onBack = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.VOICE_ID -> VoiceIdScreen(
                controller = controller,
                onBack = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.TASKS -> TasksScreen(
                taskPlanManager = controller.taskPlanManager,
                onBack = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.DEVICE_STORAGE -> DeviceStorageScreen(
                onBack = { destination = SettingsDestination.MAIN }
            )
            SettingsDestination.SOCIAL -> SocialLinksScreen(
                socialIntegration = controller.socialIntegration,
                onBack = { destination = SettingsDestination.MAIN }
            )
        }
    }
}

@Composable
private fun SettingsMainList(
    maskedApiKey: String,
    selectedVoice: JarvisVoice,
    wakeWordEnabled: Boolean,
    wakeModelBundled: Boolean,
    isDarkTheme: Boolean,
    accessibilityStatus: AccessibilityStatus,
    memorySummary: String,
    voiceIdSummary: String,
    taskSummary: String,
    draftSummary: String,
    onNavigate: (SettingsDestination) -> Unit,
    onWakeToggle: () -> Unit,
    onThemeToggle: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = stringResource(R.string.action_settings), onBack = onBack)
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        // Core Master PDF 5 rows
        SettingsRow(stringResource(R.string.settings_api_key), maskedApiKey, "settings_row_api_key") {
            onNavigate(SettingsDestination.API_KEY)
        }
        SettingsRow(stringResource(R.string.settings_voice), selectedVoice.displayName, "settings_row_voice") {
            onNavigate(SettingsDestination.VOICE)
        }
        SettingsRow(
            stringResource(R.string.settings_wake_word),
            when {
                !wakeWordEnabled -> stringResource(R.string.value_off)
                !wakeModelBundled -> "on (no model)"
                else -> stringResource(R.string.value_on)
            },
            "settings_row_wake_word",
            onWakeToggle
        )
        SettingsRow(
            stringResource(R.string.settings_theme),
            if (isDarkTheme) stringResource(R.string.value_black) else stringResource(R.string.value_white),
            "settings_row_theme",
            onThemeToggle
        )
        SettingsRow(
            stringResource(R.string.settings_phone_control),
            when (accessibilityStatus) {
                AccessibilityStatus.CONNECTED -> stringResource(R.string.value_on)
                AccessibilityStatus.ENABLED_NOT_BOUND -> "stopped by os"
                AccessibilityStatus.OFF -> stringResource(R.string.value_off)
            },
            "settings_row_phone_control"
        ) {
            onNavigate(SettingsDestination.ACCESSIBILITY)
        }

        // Combined Addendum Stage 2-7 rows
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = "features",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        SettingsRow("memory", memorySummary, "settings_row_memory") {
            onNavigate(SettingsDestination.MEMORY)
        }
        SettingsRow("voice id", voiceIdSummary, "settings_row_voice_id") {
            onNavigate(SettingsDestination.VOICE_ID)
        }
        SettingsRow("tasks", taskSummary, "settings_row_tasks") {
            onNavigate(SettingsDestination.TASKS)
        }
        SettingsRow("device & storage", "live", "settings_row_device_storage") {
            onNavigate(SettingsDestination.DEVICE_STORAGE)
        }
        SettingsRow("youtube & instagram", draftSummary, "settings_row_social") {
            onNavigate(SettingsDestination.SOCIAL)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsRow(
    label: String,
    value: String,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(vertical = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
        Text(value, style = MaterialTheme.typography.labelMedium, color = palette.secondary)
    }
    HorizontalDivider(thickness = 1.dp, color = palette.hairline)
}

@Composable
internal fun SettingsTopBar(
    title: String,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val cdBack = stringResource(R.string.cd_back_link)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = palette.foreground)
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("settings_back_button")
                .clickable(onClick = onBack)
                .semantics { contentDescription = cdBack },
            contentAlignment = Alignment.CenterEnd
        ) {
            Text(
                text = stringResource(R.string.action_back),
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondary
            )
        }
    }
}
