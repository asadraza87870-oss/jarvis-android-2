package com.jarvis.assistant.data

import android.content.Context
import com.jarvis.assistant.tools.BlockedApps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class MemoryEntry(
    val id: String,
    val speaker: String, // e.g., "Asad" or enrolled speaker name
    val topic: String,
    val content: String,
    val isPrivate: Boolean,
    val updatedAtMs: Long
)

sealed interface MemoryWriteResult {
    data class Saved(val entry: MemoryEntry) : MemoryWriteResult
    data class Rejected(val reason: String) : MemoryWriteResult
}

/**
 * On-device speaker-separated personal memory store (no cloud upload, no fake memories).
 * Automatically rejects API keys, passwords, PINs, OTPs, and Luhn-valid payment cards.
 * Never exposes owner private memories in guest mode or to a different speaker.
 */
class MemoryStore(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, FILE_NAME)
    private val pinPrefs = appContext.getSharedPreferences(PIN_PREFS, Context.MODE_PRIVATE)

    private val _entries = MutableStateFlow<List<MemoryEntry>>(loadFromDisk())
    val entries: StateFlow<List<MemoryEntry>> = _entries.asStateFlow()

    private val _guestMode = MutableStateFlow(false)
    val guestMode: StateFlow<Boolean> = _guestMode.asStateFlow()

    private val _privateUnlocked = MutableStateFlow(false)
    val privateUnlocked: StateFlow<Boolean> = _privateUnlocked.asStateFlow()

    fun setGuestMode(enabled: Boolean) {
        _guestMode.value = enabled
        if (enabled) _privateUnlocked.value = false
    }

    fun hasOwnerPin(): Boolean = !pinPrefs.getString(KEY_PIN_HASH, null).isNullOrEmpty()

    fun setOwnerPin(pin: String): Boolean {
        val cleaned = pin.trim()
        if (cleaned.length < 4 || !cleaned.all { it.isDigit() }) return false
        pinPrefs.edit().putString(KEY_PIN_HASH, sha256(cleaned)).apply()
        _privateUnlocked.value = true
        return true
    }

    fun verifyOwnerPin(pin: String): Boolean {
        val expected = pinPrefs.getString(KEY_PIN_HASH, null) ?: return false
        val ok = sha256(pin.trim()) == expected
        if (ok) _privateUnlocked.value = true
        return ok
    }

    fun markDeviceUnlocked() {
        _privateUnlocked.value = true
    }

    fun lockPrivateMemories() {
        _privateUnlocked.value = false
    }

    fun remember(
        topic: String,
        content: String,
        speaker: String = OWNER_SPEAKER,
        isPrivate: Boolean = false
    ): MemoryWriteResult {
        val cleanTopic = topic.trim()
        val cleanContent = content.trim()
        if (cleanTopic.isEmpty() || cleanContent.isEmpty()) {
            return MemoryWriteResult.Rejected("topic and content required")
        }
        val secretReason = detectSecret(cleanTopic, cleanContent)
        if (secretReason != null) {
            return MemoryWriteResult.Rejected(secretReason)
        }
        val owner = speaker.trim().ifEmpty { OWNER_SPEAKER }
        val entry = MemoryEntry(
            id = UUID.randomUUID().toString().take(8),
            speaker = owner,
            topic = cleanTopic.take(60),
            content = cleanContent.take(500),
            isPrivate = isPrivate,
            updatedAtMs = System.currentTimeMillis()
        )
        val updated = listOf(entry) + _entries.value.filterNot {
            it.speaker.equals(owner, ignoreCase = true) &&
                it.topic.equals(cleanTopic, ignoreCase = true)
        }
        persist(updated)
        return MemoryWriteResult.Saved(entry)
    }

    fun update(id: String, newContent: String): MemoryWriteResult {
        val existing = _entries.value.firstOrNull { it.id == id }
            ?: return MemoryWriteResult.Rejected("memory not found")
        val cleanContent = newContent.trim()
        val secretReason = detectSecret(existing.topic, cleanContent)
        if (secretReason != null) return MemoryWriteResult.Rejected(secretReason)
        val revised = existing.copy(content = cleanContent.take(500), updatedAtMs = System.currentTimeMillis())
        persist(_entries.value.map { if (it.id == id) revised else it })
        return MemoryWriteResult.Saved(revised)
    }

    fun delete(id: String): Boolean {
        val before = _entries.value.size
        val after = _entries.value.filterNot { it.id == id }
        if (after.size == before) return false
        persist(after)
        return true
    }

    fun deleteAllForSpeaker(speaker: String) {
        persist(_entries.value.filterNot { it.speaker.equals(speaker, ignoreCase = true) })
    }

    fun recall(
        query: String,
        activeSpeaker: String,
        allowPrivate: Boolean
    ): List<MemoryEntry> {
        if (_guestMode.value && activeSpeaker.equals(OWNER_SPEAKER, ignoreCase = true)) {
            return emptyList()
        }
        val q = query.trim().lowercase()
        return _entries.value.filter { entry ->
            val sameSpeaker = entry.speaker.equals(activeSpeaker, ignoreCase = true)
            val privacyOk = !entry.isPrivate || (allowPrivate && !_guestMode.value)
            val queryOk = q.isEmpty() ||
                entry.topic.lowercase().contains(q) ||
                entry.content.lowercase().contains(q)
            sameSpeaker && privacyOk && queryOk
        }
    }

    private fun loadFromDisk(): List<MemoryEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MemoryEntry(
                            id = o.optString("id"),
                            speaker = o.optString("speaker", OWNER_SPEAKER),
                            topic = o.optString("topic"),
                            content = o.optString("content"),
                            isPrivate = o.optBoolean("isPrivate", false),
                            updatedAtMs = o.optLong("updatedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<MemoryEntry>) {
        _entries.value = list
        runCatching {
            val arr = JSONArray()
            for (e in list) {
                arr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("speaker", e.speaker)
                        .put("topic", e.topic)
                        .put("content", e.content)
                        .put("isPrivate", e.isPrivate)
                        .put("updatedAtMs", e.updatedAtMs)
                )
            }
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val OWNER_SPEAKER = "Asad"
        const val GUEST_SPEAKER = "Guest"
        private const val FILE_NAME = "jarvis_memories.json"
        private const val PIN_PREFS = "jarvis_memory_pin"
        private const val KEY_PIN_HASH = "pin_sha256"

        private val SECRET_PATTERNS = listOf(
            Regex("(?i)(api[_\\s-]?key|aiza[0-9a-z_-]{15,})"),
            Regex("(?i)\\b(password|passwd|passcode|otp|one[-\\s]?time|cvv|cvc|pin code|atm pin)\\b")
        )

        fun detectSecret(topic: String, content: String): String? {
            val combined = "$topic $content"
            if (BlockedApps.containsCardNumber(combined)) {
                return "payment card numbers cannot be stored in memory"
            }
            if (SECRET_PATTERNS.any { it.containsMatchIn(combined) }) {
                return "passwords, api keys, pins, and otps cannot be stored in memory"
            }
            return null
        }
    }
}
