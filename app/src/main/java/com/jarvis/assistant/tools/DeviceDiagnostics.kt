package com.jarvis.assistant.tools

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.jarvis.assistant.data.SystemClockProvider
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

data class DeviceStatusSnapshot(
    val dateTime: String,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float,
    val networkType: String,
    val volumePercent: Int,
    val storageTotalBytes: Long,
    val storageUsedBytes: Long,
    val storageFreeBytes: Long,
    val appCacheBytes: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("ok", true)
        .put("date_time", dateTime)
        .put("battery_percent", batteryPercent)
        .put("charging", isCharging)
        .put("battery_temp_c", batteryTempC)
        .put("network", networkType)
        .put("media_volume_percent", volumePercent)
        .put("storage_total", DeviceDiagnostics.formatBytes(storageTotalBytes))
        .put("storage_used", DeviceDiagnostics.formatBytes(storageUsedBytes))
        .put("storage_free", DeviceDiagnostics.formatBytes(storageFreeBytes))
        .put("jarvis_cache_size", DeviceDiagnostics.formatBytes(appCacheBytes))
}

data class StorageCleanupReport(
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val internalCacheBytes: Long,
    val externalCacheBytes: Long
) {
    val safeCleanupTotalBytes: Long get() = internalCacheBytes + externalCacheBytes

    fun toJson(): JSONObject = JSONObject()
        .put("ok", true)
        .put("total", DeviceDiagnostics.formatBytes(totalBytes))
        .put("used", DeviceDiagnostics.formatBytes(usedBytes))
        .put("free", DeviceDiagnostics.formatBytes(freeBytes))
        .put("safe_candidates", JSONObject()
            .put("jarvis_internal_cache", DeviceDiagnostics.formatBytes(internalCacheBytes))
            .put("jarvis_external_cache", DeviceDiagnostics.formatBytes(externalCacheBytes))
            .put("total_safe_bytes", safeCleanupTotalBytes)
        )
        .put(
            "note",
            "Personal photos, videos, downloads, documents, and other apps are NEVER auto-deleted. Ask owner confirmation before clearing cache or open Android Storage Settings."
        )
}

/**
 * Stage 5 real Android device status and safe storage analyzer.
 * Reports ONLY real Android API values — never invents estimates or auto-deletes personal files.
 */
object DeviceDiagnostics {
    fun readStatus(context: Context): DeviceStatusSnapshot {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val batteryPct = if (level >= 0) ((level * 100f) / scale).roundToInt() else -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0

        val network = readNetworkType(context)
        val volPct = readMediaVolumePercent(context)
        val (total, used, free) = readStorageBytes()
        val cacheBytes = dirSize(context.cacheDir) + dirSize(context.externalCacheDir)

        return DeviceStatusSnapshot(
            dateTime = SystemClockProvider.formatCurrentDateTime(),
            batteryPercent = batteryPct,
            isCharging = charging,
            batteryTempC = tempTenths / 10f,
            networkType = network,
            volumePercent = volPct,
            storageTotalBytes = total,
            storageUsedBytes = used,
            storageFreeBytes = free,
            appCacheBytes = cacheBytes
        )
    }

    fun analyzeStorage(context: Context): StorageCleanupReport {
        val (total, used, free) = readStorageBytes()
        return StorageCleanupReport(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            internalCacheBytes = dirSize(context.cacheDir),
            externalCacheBytes = dirSize(context.externalCacheDir)
        )
    }

    /**
     * Clears ONLY Jarvis's own safe app cache directory after explicit owner confirmation.
     */
    fun clearSafeAppCache(context: Context): Long {
        val before = dirSize(context.cacheDir) + dirSize(context.externalCacheDir)
        deleteChildren(context.cacheDir)
        deleteChildren(context.externalCacheDir)
        val after = dirSize(context.cacheDir) + dirSize(context.externalCacheDir)
        return (before - after).coerceAtLeast(0L)
    }

    fun openAndroidStorageSettings(context: Context) {
        val intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun readNetworkType(context: Context): String {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return "unknown"
        val active = cm.activeNetwork ?: return "offline"
        val caps = cm.getNetworkCapabilities(active) ?: return "offline"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "connected"
        }
    }

    private fun readMediaVolumePercent(context: Context): Int {
        val am = context.getSystemService(AudioManager::class.java) ?: return -1
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur.toFloat() / max) * 100f).roundToInt()
    }

    private fun readStorageBytes(): Triple<Long, Long, Long> {
        return runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            val total = stat.totalBytes
            val free = stat.availableBytes
            Triple(total, (total - free).coerceAtLeast(0L), free)
        }.getOrDefault(Triple(0L, 0L, 0L))
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }

    private fun deleteChildren(dir: File?) {
        if (dir == null || !dir.exists()) return
        dir.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.ENGLISH, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.ENGLISH, "%.1f MB", mb)
        return String.format(Locale.ENGLISH, "%.2f GB", mb / 1024.0)
    }
}
