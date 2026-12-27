package com.jarvis.assistant.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.jarvis.assistant.data.SystemClockProvider
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.wake.WakeWordStatus

/**
 * Minimal monochrome home screen containing ONLY:
 * (1) centered Fibonacci orb, (2) monospace status line underneath,
 * (3) plain text "settings" link top-right, and (4) hidden debug row toggled by long-pressing status.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    orbState: OrbState,
    audioLevel: Float,
    hasApiKey: Boolean,
    statusOverride: String?,
    transientError: String?,
    wakeStatus: WakeWordStatus,
    onOrbClick: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    var debugVisible by remember { mutableStateOf(false) }
    var debugState by remember { mutableStateOf<OrbState?>(null) }
    var debugAudio by remember { mutableFloatStateOf(0.35f) }
    var debugPulse by remember { mutableStateOf(true) }

    val displayedState = debugState ?: orbState
    val displayedAudio = if (debugState != null) debugAudio else audioLevel

    val statusText = when {
        !transientError.isNullOrBlank() -> transientError
        !statusOverride.isNullOrBlank() -> statusOverride
        debugState != null -> debugState!!.statusLabel
        orbState == OrbState.STANDBY && !hasApiKey -> stringResource(R.string.status_add_api_key)
        else -> orbState.statusLabel
    }

    val cdOrb = stringResource(R.string.cd_orb)
    val cdSettings = stringResource(R.string.cd_settings_link)
    val cdStatus = stringResource(R.string.cd_status_line)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
    ) {
        // Plain text "settings" link top-right (no gear icon)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .minimumInteractiveComponentSize()
                .testTag("settings_link")
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenSettings
                )
                .semantics { contentDescription = cdSettings },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.action_settings),
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondary
            )
        }

        // Centered Orb + monospace status line
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            JarvisOrb(
                state = displayedState,
                audioLevel = displayedAudio,
                pulseEnabled = debugPulse,
                contentDescription = cdOrb,
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .aspectRatio(1f)
                    .testTag("jarvis_orb")
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOrbClick
                    )
            )

            Spacer(modifier = Modifier.height(20.dp))

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("status_line")
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (debugVisible) debugState = null },
                        onLongClick = { debugVisible = !debugVisible }
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .semantics { contentDescription = cdStatus },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (!transientError.isNullOrBlank()) palette.foreground else palette.secondary,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Hidden monochrome debug row toggled by long-pressing the status line
        if (debugVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .background(palette.background)
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .testTag("debug_panel")
            ) {
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrbState.entries.forEach { option ->
                        val selected = displayedState == option
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { debugState = if (debugState == option) null else option },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.statusLabel.take(5),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.foreground else palette.secondary
                            )
                        }
                    }
                }
                Slider(
                    value = debugAudio,
                    onValueChange = { debugAudio = it },
                    colors = SliderDefaults.colors(
                        thumbColor = palette.foreground,
                        activeTrackColor = palette.foreground,
                        inactiveTrackColor = palette.hairline
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { debugPulse = !debugPulse },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = if (debugPulse) "pulse:on" else "pulse:off",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.foreground
                        )
                    }
                    Text(
                        text = "wake:${wakeStatus.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondary
                    )
                }
                Text(
                    text = SystemClockProvider.formatCurrentDateTime(),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}
