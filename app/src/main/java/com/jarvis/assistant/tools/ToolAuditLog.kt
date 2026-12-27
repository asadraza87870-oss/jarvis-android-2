package com.jarvis.assistant.tools

import java.util.ArrayDeque

data class ToolAuditEntry(
    val timestampMs: Long,
    val tool: String,
    val ok: Boolean
)

/**
 * In-memory ring buffer storing only the last 50 tool calls (timestamp, name, ok).
 * Never logs typed text, messages, or API keys.
 */
object ToolAuditLog {
    private const val MAX_ENTRIES = 50
    private val entries = ArrayDeque<ToolAuditEntry>(MAX_ENTRIES)

    @Synchronized
    fun record(tool: String, ok: Boolean, timestampMs: Long = System.currentTimeMillis()) {
        if (entries.size >= MAX_ENTRIES) {
            entries.removeFirst()
        }
        entries.addLast(ToolAuditEntry(timestampMs, tool, ok))
    }

    @Synchronized
    fun snapshot(): List<ToolAuditEntry> = entries.toList()

    @Synchronized
    fun clear() {
        entries.clear()
    }
}
