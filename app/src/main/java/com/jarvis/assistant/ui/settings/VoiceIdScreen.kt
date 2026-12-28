package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.live.JarvisController
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun VoiceIdScreen(
    controller: JarvisController,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalJarvisPalette.current
    val scope = rememberCoroutineScope()
    val profiles by controller.speakerManager.profiles.collectAsStateWithLifecycle()
    val activeSpeaker by controller.speakerManager.activeSpeaker.collectAsStateWithLifecycle()

    var speakerName by remember { mutableStateOf("Asad") }
    var consented by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = "voice id", onBack = onBack)
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "for conversational personalization only. never unlocks the phone, approves payments, or replaces device security.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary
        )
        Spacer(modifier = Modifier.height(16.dp))
        MonochromeField("speaker name", speakerName) { speakerName = it }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { consented = !consented }
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("consent to store voice sample on device", style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
            Text(if (consented) "yes" else "no", style = MaterialTheme.typography.labelMedium, color = palette.secondary)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActionLink(
                label = if (busy) "listening..." else "enroll (3s)",
                testTag = "voiceid_enroll_button",
                emphasized = true
            ) {
                if (busy) return@ActionLink
                if (!controller.hasRecordAudioPermission()) {
                    status = "microphone permission needed"
                    return@ActionLink
                }
                if (!consented) {
                    status = "confirm consent first"
                    return@ActionLink
                }
                busy = true
                status = "speak clearly for 3 seconds..."
                scope.launch {
                    controller.wakeWordEngine.stopSync()
                    val res = controller.speakerManager.enrollFromMic(speakerName, consented = true)
                    busy = false
                    status = res.fold(
                        onSuccess = { "enrolled ${it.name}" },
                        onFailure = { it.message ?: "enrollment failed" }
                    )
                    controller.ensureBackgroundWakeWordRunning()
                }
            }

            ActionLink(
                label = "identify (2s)",
                testTag = "voiceid_identify_button"
            ) {
                if (busy) return@ActionLink
                if (!controller.hasRecordAudioPermission()) {
                    status = "microphone permission needed"
                    return@ActionLink
                }
                busy = true
                status = "listening to identify..."
                scope.launch {
                    controller.wakeWordEngine.stopSync()
                    val match = controller.speakerManager.identifyFromMic()
                    busy = false
                    val pct = (match.confidence * 100f).roundToInt()
                    status = if (match.isConfident) {
                        "identified: ${match.speakerName} ($pct%)"
                    } else {
                        "not confidently identified ($pct%) — guest mode advised"
                    }
                    controller.ensureBackgroundWakeWordRunning()
                }
            }
        }

        if (!status.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(status!!, style = MaterialTheme.typography.labelSmall, color = palette.foreground)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "active speaker: ${activeSpeaker ?: "not verified"}",
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondary
        )
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (profiles.isEmpty()) {
                item {
                    Text(
                        "no enrolled voice profiles yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondary,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }
            }
            items(profiles, key = { it.name }) { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(p.name, style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                    ActionLink(label = "remove", testTag = "voiceid_delete_${p.name}") {
                        controller.speakerManager.deleteProfile(p.name)
                        controller.memoryStore.deleteAllForSpeaker(p.name)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }
    }
}
