package com.jarvis.assistant.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID

data class SocialDraft(
    val id: String,
    val platform: String, // "youtube" or "instagram"
    val title: String,
    val description: String,
    val tags: String,
    val createdAtMs: Long
)

/**
 * Stage 7 official, safe YouTube & Instagram integration helper.
 * Never scrapes private data, asks for passwords, or bypasses login/2FA.
 * Requires explicit owner confirmation before launching share/publish handoffs.
 */
class SocialIntegration(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, FILE_NAME)

    private val _drafts = MutableStateFlow<List<SocialDraft>>(load())
    val drafts: StateFlow<List<SocialDraft>> = _drafts.asStateFlow()

    fun openYouTubeSearch(query: String): JSONObject {
        val clean = query.trim()
        if (clean.isEmpty()) return JSONObject().put("ok", false).put("error", "query empty")
        val url = "https://www.youtube.com/results?search_query=${URLEncoder.encode(clean, "UTF-8")}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            JSONObject().put("ok", true).put("opened_url", url)
        }.getOrElse {
            JSONObject().put("ok", false).put("error", "cannot_open_youtube")
        }
    }

    fun saveDraft(
        platform: String,
        title: String,
        description: String,
        tags: String = ""
    ): SocialDraft {
        val normalized = if (platform.lowercase().contains("insta")) "instagram" else "youtube"
        val draft = SocialDraft(
            id = UUID.randomUUID().toString().take(8),
            platform = normalized,
            title = title.trim().take(120),
            description = description.trim().take(1500),
            tags = tags.trim().take(250),
            createdAtMs = System.currentTimeMillis()
        )
        persist(listOf(draft) + _drafts.value.take(MAX_DRAFTS - 1))
        return draft
    }

    fun shareDraft(draft: SocialDraft): Boolean {
        val text = buildString {
            if (draft.title.isNotBlank()) appendLine(draft.title)
            if (draft.description.isNotBlank()) appendLine(draft.description)
            if (draft.tags.isNotBlank()) append(draft.tags)
        }.trim()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, draft.title)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share ${draft.platform} draft").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun deleteDraft(id: String) {
        persist(_drafts.value.filterNot { it.id == id })
    }

    private fun load(): List<SocialDraft> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        SocialDraft(
                            id = o.optString("id"),
                            platform = o.optString("platform", "youtube"),
                            title = o.optString("title"),
                            description = o.optString("description"),
                            tags = o.optString("tags"),
                            createdAtMs = o.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<SocialDraft>) {
        _drafts.value = list
        runCatching {
            val arr = JSONArray()
            for (d in list) {
                arr.put(
                    JSONObject()
                        .put("id", d.id)
                        .put("platform", d.platform)
                        .put("title", d.title)
                        .put("description", d.description)
                        .put("tags", d.tags)
                        .put("createdAtMs", d.createdAtMs)
                )
            }
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        private const val FILE_NAME = "jarvis_social_drafts.json"
        private const val MAX_DRAFTS = 25
    }
}
