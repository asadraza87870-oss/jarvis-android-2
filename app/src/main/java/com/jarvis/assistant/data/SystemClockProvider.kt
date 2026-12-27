package com.jarvis.assistant.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Reads the real Android system clock and active device timezone at request time.
 * Uses Asia/Kolkata only when the device timezone actually is India; never hardcodes stale time.
 */
object SystemClockProvider {
    fun formatCurrentDateTime(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val formatter = SimpleDateFormat("EEEE, dd MMMM yyyy, hh:mm:ss a", Locale.ENGLISH).apply {
            this.timeZone = timeZone
        }
        val zoneLabel = if (timeZone.id == "Asia/Kolkata" || timeZone.id == "Asia/Calcutta") {
            "IST (Asia/Kolkata)"
        } else {
            "${timeZone.displayName} (${timeZone.id})"
        }
        return "${formatter.format(Date(nowMillis))} — $zoneLabel"
    }
}
