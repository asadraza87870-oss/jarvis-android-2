package com.jarvis.assistant.ui.orb

enum class OrbState(val statusLabel: String) {
    STANDBY("standby"),
    LISTENING("listening"),
    THINKING("thinking"),
    SPEAKING("speaking")
}
