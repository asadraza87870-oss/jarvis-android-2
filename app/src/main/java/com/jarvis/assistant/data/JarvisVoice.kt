package com.jarvis.assistant.data

enum class JarvisVoice(val apiName: String, val isFemale: Boolean) {
    AOEDE("Aoede", true),
    CHARON("Charon", false),
    KORE("Kore", true),
    FENRIR("Fenrir", false),
    PUCK("Puck", false),
    LEDA("Leda", true),
    ORUS("Orus", false),
    ZEPHYR("Zephyr", true);

    val displayName: String get() = apiName.lowercase()

    companion object {
        val DEFAULT = KORE

        fun fromName(raw: String?): JarvisVoice? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.trim()
            return entries.firstOrNull { it.apiName.equals(cleaned, ignoreCase = true) }
        }
    }
}
