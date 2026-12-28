package com.jarvis.assistant.tools

/**
 * Classifies natural Hindi, English, Roman Hindi, and Hinglish user requests
 * before taking action so Jarvis never mistakenly opens YouTube or guesses actions.
 */
enum class RequestIntent(val label: String) {
    QUESTION("question"),
    WEB_RESEARCH("web_research"),
    YOUTUBE_SEARCH("youtube_search"),
    SHOPPING_COMPARISON("shopping_comparison"),
    PHONE_ACTION("phone_action"),
    TASK_PLANNING("task_planning"),
    MEMORY("memory"),
    SOCIAL_DRAFT("social_draft")
}

object IntentClassifier {
    private val YOUTUBE_EXPLICIT_TRIGGERS = listOf(
        "youtube", "yt ", "you tube", "video search", "play video", "video dikhao",
        "video chalao", "youtube pe", "youtube par", "search on youtube"
    )
    private val SHOPPING_TRIGGERS = listOf(
        "flipkart", "amazon", "compare", "price", "buy", "kharid", "shopping",
        "review", "return policy", "warranty", "best phone", "under ", "mehenga", "sasta"
    )
    private val RESEARCH_TRIGGERS = listOf(
        "latest", "news", "today news", "current", "search online", "internet",
        "google", "aaj ki khabar", "update", "score", "weather", "mausam", "wiki"
    )
    private val MEMORY_TRIGGERS = listOf(
        "remember", "yaad rakh", "bhool ja", "forget", "what do you remember",
        "kya yaad hai", "my memory", "save preference", "update memory"
    )
    private val SOCIAL_TRIGGERS = listOf(
        "instagram", "insta", "reel caption", "upload draft", "youtube title",
        "youtube description", "caption banao", "post draft"
    )
    private val TASK_TRIGGERS = listOf(
        "plan", "step by step", "steps", "task", "multi-step", "complete this"
    )
    private val PHONE_TRIGGERS = listOf(
        "alarm", "timer", "volume", "flashlight", "torch", "call ", "phone lagao",
        "open ", "kholo", "storage", "battery", "space"
    )

    fun classify(rawInput: String): RequestIntent {
        val text = " ${rawInput.trim().lowercase()} "
        return when {
            YOUTUBE_EXPLICIT_TRIGGERS.any { text.contains(it) } -> RequestIntent.YOUTUBE_SEARCH
            SOCIAL_TRIGGERS.any { text.contains(it) } -> RequestIntent.SOCIAL_DRAFT
            MEMORY_TRIGGERS.any { text.contains(it) } -> RequestIntent.MEMORY
            SHOPPING_TRIGGERS.any { text.contains(it) } -> RequestIntent.SHOPPING_COMPARISON
            PHONE_TRIGGERS.any { text.contains(it) } -> RequestIntent.PHONE_ACTION
            TASK_TRIGGERS.any { text.contains(it) } -> RequestIntent.TASK_PLANNING
            RESEARCH_TRIGGERS.any { text.contains(it) } -> RequestIntent.WEB_RESEARCH
            else -> RequestIntent.QUESTION
        }
    }
}
