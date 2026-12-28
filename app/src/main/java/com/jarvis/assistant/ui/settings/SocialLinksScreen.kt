package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.tools.SocialIntegration
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun SocialLinksScreen(
    socialIntegration: SocialIntegration,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val palette = LocalJarvisPalette.current
    val drafts by socialIntegration.drafts.collectAsStateWithLifecycle()

    var platform by remember { mutableStateOf("youtube") }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 24.dp)
            .widthIn(max = 600.dp)
    ) {
        SettingsTopBar(title = "youtube & instagram", onBack = onBack)
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            "official handoffs and drafts only. never scrapes private profiles, asks for passwords, or publishes without your confirmation.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.secondary
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ActionLink("platform: $platform", "social_platform_toggle", emphasized = true) {
                platform = if (platform == "youtube") "instagram" else "youtube"
            }
            ActionLink("search youtube", "social_yt_search") {
                val query = title.ifBlank { "latest tech" }
                socialIntegration.openYouTubeSearch(query)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        MonochromeField("title or video topic", title) { title = it }
        Spacer(modifier = Modifier.height(8.dp))
        MonochromeField("description or caption", description) { description = it }
        Spacer(modifier = Modifier.height(8.dp))
        MonochromeField("tags / hashtags", tags) { tags = it }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.End
        ) {
            ActionLink("save draft", "social_save_draft", emphasized = true) {
                if (title.isBlank() && description.isBlank()) {
                    notice = "enter title or description"
                    return@ActionLink
                }
                socialIntegration.saveDraft(platform, title, description, tags)
                title = ""
                description = ""
                tags = ""
                notice = "draft saved"
            }
        }
        if (!notice.isNullOrBlank()) {
            Text(notice!!, style = MaterialTheme.typography.labelSmall, color = palette.foreground)
        }
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(thickness = 1.dp, color = palette.hairline)

        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            items(drafts, key = { it.id }) { d ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                    Text("${d.platform} — ${d.title.ifBlank { "(untitled)" }}", style = MaterialTheme.typography.bodyLarge, color = palette.foreground)
                    if (d.description.isNotBlank()) {
                        Text(d.description, style = MaterialTheme.typography.bodyMedium, color = palette.secondary)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ActionLink("share draft", "social_share_${d.id}", emphasized = true) {
                            socialIntegration.shareDraft(d)
                        }
                        ActionLink("delete", "social_delete_${d.id}") {
                            socialIntegration.deleteDraft(d.id)
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }
        }
    }
}
