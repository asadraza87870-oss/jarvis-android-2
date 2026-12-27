package com.jarvis.assistant.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.live.ApiKeyTestResult
import com.jarvis.assistant.live.ApiKeyTester
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.launch

@Composable
fun ApiKeyEntryScreen(
    initialKey: String,
    currentVoice: JarvisVoice,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var keyText by remember { mutableStateOf(initialKey) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = stringResource(R.string.settings_api_key), onBack = onCancel)

        Spacer(modifier = Modifier.height(24.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline)
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            if (keyText.isEmpty()) {
                Text(
                    text = stringResource(R.string.api_key_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.secondary
                )
            }
            BasicTextField(
                value = keyText,
                onValueChange = {
                    keyText = it.trim()
                    testStatus = null
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.foreground),
                cursorBrush = SolidColor(palette.foreground),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("api_key_input")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.api_key_note),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary
        )

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActionLink(
                label = stringResource(R.string.action_paste),
                testTag = "api_key_paste_button"
            ) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip: ClipData? = cm?.primaryClip
                val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                if (!pasted.isNullOrBlank()) {
                    keyText = pasted.trim()
                    testStatus = null
                }
            }
            ActionLink(
                label = stringResource(R.string.action_clear),
                testTag = "api_key_clear_button"
            ) {
                keyText = ""
                testStatus = null
                onClear()
            }
            ActionLink(
                label = if (isTesting) stringResource(R.string.value_testing) else stringResource(R.string.action_test),
                testTag = "api_key_test_button"
            ) {
                if (isTesting) return@ActionLink
                isTesting = true
                testStatus = "testing"
                scope.launch {
                    val result = ApiKeyTester.test(keyText, currentVoice)
                    isTesting = false
                    testStatus = when (result) {
                        is ApiKeyTestResult.Ok -> "ok"
                        is ApiKeyTestResult.Failed -> "failed (${result.reason})"
                    }
                }
            }
        }

        if (!testStatus.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = testStatus!!,
                style = MaterialTheme.typography.labelMedium,
                color = palette.foreground,
                modifier = Modifier.testTag("api_key_test_status")
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActionLink(label = stringResource(R.string.action_cancel), testTag = "api_key_cancel_button", onClick = onCancel)
            ActionLink(
                label = stringResource(R.string.action_save),
                testTag = "api_key_save_button",
                emphasized = true
            ) {
                onSave(keyText.trim())
            }
        }
    }
}

@Composable
internal fun ActionLink(
    label: String,
    testTag: String,
    emphasized: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (emphasized) palette.foreground else palette.secondary
        )
    }
}
