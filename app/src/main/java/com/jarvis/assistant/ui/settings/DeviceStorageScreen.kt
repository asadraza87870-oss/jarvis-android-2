package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.jarvis.assistant.tools.DeviceDiagnostics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun DeviceStorageScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current

    var status by remember { mutableStateOf(DeviceDiagnostics.readStatus(context)) }
    var confirmClear by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = "device & storage", onBack = onBack)
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        DiagRow("clock", status.dateTime)
        DiagRow("battery", "${status.batteryPercent}%${if (status.isCharging) " (charging)" else ""} • ${status.batteryTempC}°C")
        DiagRow("network", status.networkType)
        DiagRow("media volume", "${status.volumePercent}%")
        DiagRow("storage used", "${DeviceDiagnostics.formatBytes(status.storageUsedBytes)} / ${DeviceDiagnostics.formatBytes(status.storageTotalBytes)}")
        DiagRow("storage free", DeviceDiagnostics.formatBytes(status.storageFreeBytes))
        DiagRow("safe cache", DeviceDiagnostics.formatBytes(status.appCacheBytes))

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "personal photos, videos, downloads, documents, and app data are never deleted automatically.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary
        )

        if (!notice.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(notice!!, style = MaterialTheme.typography.labelSmall, color = palette.foreground)
        }

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActionLink(label = "refresh", testTag = "diag_refresh_button") {
                status = DeviceDiagnostics.readStatus(context)
                notice = "refreshed from android"
            }
            ActionLink(label = "clear cache", testTag = "diag_clear_cache_button", emphasized = true) {
                confirmClear = true
            }
            ActionLink(label = "storage settings", testTag = "diag_open_storage_button") {
                DeviceDiagnostics.openAndroidStorageSettings(context)
            }
        }
    }

    if (confirmClear) {
        Dialog(onDismissRequest = { confirmClear = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.background)
                    .border(1.dp, palette.hairline)
                    .padding(24.dp)
            ) {
                Text("clear jarvis cache?", style = MaterialTheme.typography.titleMedium, color = palette.foreground)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    "only temporary jarvis cache (${DeviceDiagnostics.formatBytes(status.appCacheBytes)}) will be cleared. no personal files are touched.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondary
                )
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ActionLink("cancel", "cache_cancel_button") { confirmClear = false }
                    ActionLink("confirm", "cache_confirm_button", emphasized = true) {
                        val freed = DeviceDiagnostics.clearSafeAppCache(context)
                        status = DeviceDiagnostics.readStatus(context)
                        notice = "freed ${DeviceDiagnostics.formatBytes(freed)}"
                        confirmClear = false
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    val palette = LocalJarvisPalette.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.secondary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
    }
    HorizontalDivider(thickness = 1.dp, color = palette.hairline)
}
