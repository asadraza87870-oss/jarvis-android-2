package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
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
import com.example.R
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.live.VoicePreviewPlayer
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

private enum class SettingsDestination {
    MAIN, API_KEY, VOICE, ACCESSIBILITY
}

/**
 * Full-screen monochrome settings with EXACTLY 5 rows separated by 1px hairline dividers.
 */
@Composable
fun SettingsScreen(
    maskedApiKey: String,
    rawApiKeyProvider: () -> String,
    selectedVoice: JarvisVoice,
    wakeWordEnabled: Boolean,
    wakeModelBundled: Boolean,
    isDarkTheme: Boolean,
    previewPlayer: VoicePreviewPlayer,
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
    var accessibilityEnabled by remember { mutableStateOf(JarvisAccessibilityService.isEnabled(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityEnabled = JarvisAccessibilityService.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AnimatedContent(
        targetState = destination,
        transitionSpec = {
            fadeIn(tween(220)) togetherWith fadeOut(tween(180))
        },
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
                    accessibilityEnabled = accessibilityEnabled,
                    onApiKeyClick = { destination = SettingsDestination.API_KEY },
                    onVoiceClick = { destination = SettingsDestination.VOICE },
                    onWakeToggle = { onToggleWakeWord(!wakeWordEnabled) },
                    onThemeToggle = { onToggleTheme(!isDarkTheme) },
                    onPhoneControlClick = { destination = SettingsDestination.ACCESSIBILITY },
                    onBack = onClose
                )
            }
            SettingsDestination.API_KEY -> {
                ApiKeyEntryScreen(
                    initialKey = remember { rawApiKeyProvider() },
                    currentVoice = selectedVoice,
                    onSave = {
                        onSaveApiKey(it)
                        destination = SettingsDestination.MAIN
                    },
                    onClear = onClearApiKey,
                    onCancel = { destination = SettingsDestination.MAIN }
                )
            }
            SettingsDestination.VOICE -> {
                VoicePickerScreen(
                    selectedVoice = selectedVoice,
                    apiKey = remember { rawApiKeyProvider() },
                    previewPlayer = previewPlayer,
                    onSelectVoice = onSelectVoice,
                    onBack = { destination = SettingsDestination.MAIN }
                )
            }
            SettingsDestination.ACCESSIBILITY -> {
                AccessibilityExplainerScreen(
                    isEnabled = accessibilityEnabled,
                    onBack = { destination = SettingsDestination.MAIN }
                )
            }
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
    accessibilityEnabled: Boolean,
    onApiKeyClick: () -> Unit,
    onVoiceClick: () -> Unit,
    onWakeToggle: () -> Unit,
    onThemeToggle: () -> Unit,
    onPhoneControlClick: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = stringResource(R.string.action_settings), onBack = onBack)
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        // Row 1 — api key
        SettingsRow(
            label = stringResource(R.string.settings_api_key),
            value = maskedApiKey,
            testTag = "settings_row_api_key",
            onClick = onApiKeyClick
        )
        // Row 2 — voice
        SettingsRow(
            label = stringResource(R.string.settings_voice),
            value = selectedVoice.displayName,
            testTag = "settings_row_voice",
            onClick = onVoiceClick
        )
        // Row 3 — wake word
        SettingsRow(
            label = stringResource(R.string.settings_wake_word),
            value = when {
                !wakeWordEnabled -> stringResource(R.string.value_off)
                !wakeModelBundled -> "on (no model)"
                else -> stringResource(R.string.value_on)
            },
            testTag = "settings_row_wake_word",
            onClick = onWakeToggle
        )
        // Row 4 — theme
        SettingsRow(
            label = stringResource(R.string.settings_theme),
            value = if (isDarkTheme) stringResource(R.string.value_black) else stringResource(R.string.value_white),
            testTag = "settings_row_theme",
            onClick = onThemeToggle
        )
        // Row 5 — phone control
        SettingsRow(
            label = stringResource(R.string.settings_phone_control),
            value = if (accessibilityEnabled) stringResource(R.string.value_on) else stringResource(R.string.value_off),
            testTag = "settings_row_phone_control",
            onClick = onPhoneControlClick
        )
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
            .padding(vertical = 22.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.foreground
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = palette.secondary
        )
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
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.foreground
        )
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
