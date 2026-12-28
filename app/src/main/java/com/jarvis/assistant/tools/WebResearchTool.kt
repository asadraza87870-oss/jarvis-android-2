package com.jarvis.assistant.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Stage 6 real-time internet knowledge & shopping comparison helper.
 * Fetches live factual sources (Wikipedia REST + DuckDuckGo Instant Answer API) with source URLs
 * and retrieved timestamps. Never fabricates ratings, prices, stock, or return eligibility.
 */
object WebResearchTool {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun searchKnowledge(query: String): JSONObject = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return@withContext JSONObject().put("ok", false).put("error", "query empty")
        }
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val wiki = fetchWikipediaSummary(clean)
        val ddg = fetchDuckDuckGoInstant(encoded)

        if (wiki == null && ddg == null) {
            return@withContext JSONObject()
                .put("ok", false)
                .put("error", "no_verified_source")
                .put("query", clean)
                .put("search_url", "https://duckduckgo.com/?q=$encoded")
                .put(
                    "uncertainty",
                    "Could not verify live information from public APIs; open search_url in browser for direct checking."
                )
        }

        val out = JSONObject()
            .put("ok", true)
            .put("query", clean)
            .put("retrieved_at_ms", System.currentTimeMillis())
        if (wiki != null) out.put("wikipedia", wiki)
        if (ddg != null) out.put("duckduckgo", ddg)
        out.put("note", "Separate verified source facts above from any unverified live claims.")
        out
    }

    /**
     * Prepares real Flipkart & web comparison links + live reference summary without fabricating prices.
     */
    suspend fun prepareProductComparison(query: String, need: String): JSONObject =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isEmpty()) {
                return@withContext JSONObject().put("ok", false).put("error", "product query empty")
            }
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val flipkartUrl = "https://www.flipkart.com/search?q=$encoded"
            val amazonUrl = "https://www.amazon.in/s?k=$encoded"
            val specUrl = "https://duckduckgo.com/?q=${URLEncoder.encode("$clean specifications review return policy warranty", "UTF-8")}"
            val summary = fetchDuckDuckGoInstant(encoded)

            JSONObject()
                .put("ok", true)
                .put("product_query", clean)
                .put("owner_need", need.trim())
                .put("flipkart_search_url", flipkartUrl)
                .put("amazon_search_url", amazonUrl)
                .put("review_search_url", specUrl)
                .put("live_reference", summary ?: JSONObject.NULL)
                .put(
                    "honesty_notice",
                    "Live store prices, stock, exact seller ratings, and return/warranty policies change rapidly and are NOT fabricated. Open the store URLs (or inspect_screen once opened) to confirm exact variant, seller, price, and return policy before recommending a purchase."
                )
        }

    private fun fetchWikipediaSummary(query: String): JSONObject? {
        return runCatching {
            val title = URLEncoder.encode(query.replace(' ', '_'), "UTF-8")
            val req = Request.Builder()
                .url("https://en.wikipedia.org/api/rest_v1/page/summary/$title")
                .header("User-Agent", "JarvisAndroidAssistant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                val extract = json.optString("extract").trim()
                if (extract.isEmpty()) return null
                JSONObject()
                    .put("title", json.optString("title"))
                    .put("extract", extract.take(700))
                    .put("timestamp", json.optString("timestamp"))
                    .put(
                        "url",
                        json.optJSONObject("content_urls")
                            ?.optJSONObject("desktop")
                            ?.optString("page")
                            .orEmpty()
                    )
            }
        }.getOrNull()
    }

    private fun fetchDuckDuckGoInstant(encodedQuery: String): JSONObject? {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.duckduckgo.com/?q=$encodedQuery&format=json&no_html=1&skip_disambig=1")
                .header("User-Agent", "JarvisAndroidAssistant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val json = JSONObject(body)
                val text = json.optString("AbstractText").trim()
                if (text.isEmpty()) return null
                JSONObject()
                    .put("heading", json.optString("Heading"))
                    .put("summary", text.take(700))
                    .put("source", json.optString("AbstractSource"))
                    .put("url", json.optString("AbstractURL"))
            }
        }.getOrNull()
    }
}
