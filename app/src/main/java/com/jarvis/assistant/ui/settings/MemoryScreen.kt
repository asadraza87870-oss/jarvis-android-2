package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.data.MemoryStore
import com.jarvis.assistant.data.MemoryWriteResult
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun MemoryScreen(
    memoryStore: MemoryStore,
    activeSpeaker: String?,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalJarvisPalette.current
    val entries by memoryStore.entries.collectAsStateWithLifecycle()
    val guestMode by memoryStore.guestMode.collectAsStateWithLifecycle()
    val privateUnlocked by memoryStore.privateUnlocked.collectAsStateWithLifecycle()

    var topic by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }

    val speaker = if (guestMode) MemoryStore.GUEST_SPEAKER else (activeSpeaker ?: MemoryStore.OWNER_SPEAKER)
    val visible = remember(entries, speaker, guestMode, privateUnlocked) {
        entries.filter { e ->
            e.speaker.equals(speaker, ignoreCase = true) &&
                (!e.isPrivate || (!guestMode && privateUnlocked))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = "memory", onBack = onBack)
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { memoryStore.setGuestMode(!guestMode) }
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("guest mode (hide private)", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
            Text(if (guestMode) "on" else "off", style = MaterialTheme.typography.labelMedium, color = palette.secondary)
        }
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        if (!guestMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, palette.hairline)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (pinInput.isEmpty()) {
                        Text(
                            if (memoryStore.hasOwnerPin()) "enter owner pin" else "set 4+ digit pin",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.secondary
                        )
                    }
                    BasicTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.foreground),
                        cursorBrush = SolidColor(palette.foreground),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ActionLink(
                    label = if (privateUnlocked) "lock" else if (memoryStore.hasOwnerPin()) "unlock" else "set pin",
                    testTag = "memory_pin_action",
                    emphasized = true
                ) {
                    if (privateUnlocked) {
                        memoryStore.lockPrivateMemories()
                        pinInput = ""
                        notice = "private memories locked"
                    } else if (memoryStore.hasOwnerPin()) {
                        notice = if (memoryStore.verifyOwnerPin(pinInput)) "unlocked" else "wrong pin"
                        pinInput = ""
                    } else {
                        notice = if (memoryStore.setOwnerPin(pinInput)) "pin saved & unlocked" else "enter 4+ digits"
                        pinInput = ""
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = palette.hairline)
        }

        Spacer(modifier = Modifier.height(12.dp))
        MonochromeField("topic", topic) { topic = it }
        Spacer(modifier = Modifier.height(8.dp))
        MonochromeField("fact or preference", content) { content = it }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionLink(
                label = if (isPrivate) "private:on" else "private:off",
                testTag = "memory_private_toggle"
            ) { isPrivate = !isPrivate }
            ActionLink(label = "save memory", testTag = "memory_save_button", emphasized = true) {
                when (val r = memoryStore.remember(topic, content, speaker, isPrivate)) {
                    is MemoryWriteResult.Saved -> {
                        topic = ""
                        content = ""
                        notice = "saved for $speaker"
                    }
                    is MemoryWriteResult.Rejected -> notice = r.reason
                }
            }
        }

        if (!notice.isNullOrBlank()) {
            Text(notice!!, style = MaterialTheme.typography.labelSmall, color = palette.foreground)
            Spacer(modifier = Modifier.height(8.dp))
        }
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (visible.isEmpty()) {
                item {
                    Text(
                        "no saved memories for $speaker",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.secondary,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }
            }
            items(visible, key = { it.id }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${entry.topic}${if (entry.isPrivate) " (private)" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(entry.content, style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                    }
                    ActionLink(label = "delete", testTag = "memory_delete_${entry.id}") {
                        memoryStore.delete(entry.id)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }
    }
}

@Composable
internal fun MonochromeField(
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.hairline)
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.foreground),
            cursorBrush = SolidColor(palette.foreground),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
