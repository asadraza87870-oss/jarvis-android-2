package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun AccessibilityExplainerScreen(
    isEnabled: Boolean,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = stringResource(R.string.accessibility_title), onBack = onBack)

        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = if (isEnabled) "status: on" else "status: off",
            style = MaterialTheme.typography.labelMedium,
            color = palette.foreground
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.accessibility_body),
            style = MaterialTheme.typography.bodyLarge,
            color = palette.foreground
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.accessibility_steps),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary
        )

        Spacer(modifier = Modifier.height(28.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActionLink(
                label = stringResource(R.string.action_app_info),
                testTag = "accessibility_app_info_button"
            ) {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
            }
            ActionLink(
                label = stringResource(R.string.action_open_accessibility),
                testTag = "accessibility_open_button",
                emphasized = true
            ) {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }
            }
        }
    }
}
