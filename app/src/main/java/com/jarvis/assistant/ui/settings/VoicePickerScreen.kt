package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.live.VoicePreviewPlayer
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun VoicePickerScreen(
    selectedVoice: JarvisVoice,
    apiKey: String,
    previewPlayer: VoicePreviewPlayer,
    onSelectVoice: (JarvisVoice) -> Unit,
    onBack: () -> Unit
) {
    BackHandler {
        previewPlayer.stop()
        onBack()
    }
    val palette = LocalJarvisPalette.current
    var playingVoice by remember { mutableStateOf<JarvisVoice?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { previewPlayer.stop() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .widthIn(max = 600.dp)
    ) {
        Box(modifier = Modifier.padding(horizontal = 24.dp)) {
            SettingsTopBar(
                title = stringResource(R.string.settings_voice),
                onBack = {
                    previewPlayer.stop()
                    onBack()
                }
            )
        }

        Text(
            text = statusMessage ?: stringResource(R.string.voice_picker_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )

        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            items(JarvisVoice.entries, key = { it.apiName }) { voice ->
                val isSelected = voice == selectedVoice
                val isPlaying = voice == playingVoice
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { onSelectVoice(voice) }
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                        .testTag("voice_row_${voice.displayName}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isSelected) "${voice.displayName} *" else voice.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isSelected) palette.foreground else palette.secondary
                        )
                        if (voice.isFemale) {
                            Text(
                                text = "female",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondary
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("voice_play_${voice.displayName}")
                            .clickable {
                                if (isPlaying) {
                                    previewPlayer.stop()
                                    playingVoice = null
                                    statusMessage = null
                                } else {
                                    onSelectVoice(voice)
                                    previewPlayer.play(apiKey, voice) { active, err ->
                                        playingVoice = active
                                        statusMessage = err
                                    }
                                }
                            },
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = if (isPlaying) stringResource(R.string.action_stop) else stringResource(R.string.action_play),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isPlaying) palette.foreground else palette.secondary
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }
    }
}
