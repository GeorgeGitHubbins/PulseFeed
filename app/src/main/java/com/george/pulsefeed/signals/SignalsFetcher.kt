package com.george.pulsefeed.signals

import android.content.Context
import android.util.Xml
import androidx.core.text.HtmlCompat
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

data class SignalSource(
    val id: String,
    val label: String,
    val sourceName: String,
    val url: String,
    val isCustom: Boolean = false
)

data class SignalArticle(
    val title: String,
    val summary: String,
    val link: String,
    val pubDate: String,
    val source: String,
    val signalScore: Int = 0,
    val matchedTags: List<String> = emptyList()
)

object SignalsFetcher {

    private const val PREFS_NAME = "pulse_signals_prefs"
    private const val KEY_BOOKMARKS = "bookmarks_json"
    private const val KEY_CUSTOM_FEEDS = "custom_feeds_json"

    val defaultFeeds = listOf(
        SignalSource("arxiv", "arXiv AI", "arXiv cs.AI/MA", "https://export.arxiv.org/api/query?search_query=cat:cs.AI+OR+cat:cs.MA&sortBy=submittedDate&sortOrder=descending&max_results=20"),
        SignalSource("hn", "Hacker News", "Hacker News", "https://hnrss.org/frontpage"),
        SignalSource("energy", "Energy", "Carbon Brief", "https://www.carbonbrief.org/feed/"),
        SignalSource("aidev", "AI Dev", "Simon Willison", "https://simonwillison.net/atom/everything/"),
        SignalSource("world", "World", "BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml")
    )

    private val signalKeywords = listOf(
        "agentic" to "AGENTIC",
        "multi-agent" to "MULTI-AGENT",
        "agent" to "AGENTS",
        "llm" to "LLM",
        "reasoning" to "REASONING",
        "grid" to "GRID",
        "energy" to "ENERGY",
        "renewable" to "RENEWABLE",
        "solar" to "SOLAR",
        "wind" to "WIND",
        "battery" to "STORAGE",
        "climate" to "CLIMATE",
        "complex system" to "COMPLEXITY",
        "simulation" to "SIMULATION",
        "infrastructure" to "INFRA",
        "netherlands" to "NL",
        "dutch" to "NL",
        "autonomous" to "AUTONOMOUS",
        "optimization" to "OPTIMIZATION"
    )

    fun getAllFeeds(context: Context): List<SignalSource> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_FEEDS, null) ?: return defaultFeeds
        val custom = mutableListOf<SignalSource>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                custom.add(
                    SignalSource(
                        id = obj.getString("id"),
                        label = obj.getString("label"),
                        sourceName = obj.getString("label"),
                        url = obj.getString("url"),
                        isCustom = true
                    )
                )
            }
        } catch (_: Exception) {}
        return defaultFeeds + custom
    }

    fun addCustomFeed(context: Context, label: String, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = try {
            JSONArray(prefs.getString(KEY_CUSTOM_FEEDS, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }
        val obj = JSONObject().apply {
            put("id", "custom_${System.currentTimeMillis()}")
            put("label", label.trim())
            put("url", url.trim())
        }
        arr.put(obj)
        prefs.edit().putString(KEY_CUSTOM_FEEDS, arr.toString()).apply()
    }

    fun getBookmarks(context: Context): List<SignalArticle> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        val list = mutableListOf<SignalArticle>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SignalArticle(
                        title = obj.getString("title"),
                        summary = obj.optString("summary", ""),
                        link = obj.getString("link"),
                        pubDate = obj.optString("pubDate", ""),
                        source = obj.optString("source", "Saved"),
                        signalScore = obj.optInt("signalScore", 0)
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    fun isBookmarked(context: Context, link: String): Boolean {
        return getBookmarks(context).any { it.link == link }
    }

    fun toggleBookmark(context: Context, article: SignalArticle): Boolean {
        val current = getBookmarks(context).toMutableList()
        val existingIdx = current.indexOfFirst { it.link == article.link }
        val nowSaved: Boolean
        if (existingIdx >= 0) {
            current.removeAt(existingIdx)
            nowSaved = false
        } else {
            current.add(0, article)
            nowSaved = true
        }
        val arr = JSONArray()
        current.forEach { a ->
            arr.put(
                JSONObject().apply {
                    put("title", a.title)
                    put("summary", a.summary)
                    put("link", a.link)
                    put("pubDate", a.pubDate)
                    put("source", a.source)
                    put("signalScore", a.signalScore)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BOOKMARKS, arr.toString())
            .apply()
        return nowSaved
    }

    fun fetch(source: SignalSource): List<SignalArticle> {
        val connection = (URL(source.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PulseOS/2.0 (Android)")
        }

        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code from ${source.sourceName}")
            }
            connection.inputStream.use { stream ->
                parseFeed(stream, source.sourceName)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseFeed(stream: InputStream, sourceName: String): List<SignalArticle> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(stream, null)

        val articles = mutableListOf<SignalArticle>()
        var inItem = false
        var title = ""
        var description = ""
        var link = ""
        var pubDate = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.US)
                    if (tag == "item" || tag == "entry") {
                        inItem = true
                        title = ""
                        description = ""
                        link = ""
                        pubDate = ""
                    } else if (inItem) {
                        when (tag) {
                            "title" -> title = readElementText(parser)
                            "description", "summary", "content" -> {
                                val text = readElementText(parser)
                                if (description.isBlank() || text.length > description.length) {
                                    description = text
                                }
                            }
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel")
                                if (!href.isNullOrBlank()) {
                                    if (link.isBlank() || rel == "alternate") link = href
                                    skipToEndTag(parser)
                                } else {
                                    val t = readElementText(parser)
                                    if (t.isNotBlank()) link = t
                                }
                            }
                            "pubdate", "published", "updated" -> {
                                if (pubDate.isBlank()) pubDate = readElementText(parser)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase(Locale.US)
                    if ((tag == "item" || tag == "entry") && inItem) {
                        inItem = false
                        val cleanTitle = cleanHtml(title)
                        val cleanSummary = cleanHtml(description)
                        val cleanLink = link.trim()
                        if (cleanTitle.isNotBlank() && cleanLink.isNotBlank()) {
                            val combined = "$cleanTitle $cleanSummary".lowercase(Locale.US)
                            val tags = signalKeywords
                                .filter { (kw, _) -> combined.contains(kw) }
                                .map { it.second }
                                .distinct()
                                .take(3)
                            articles.add(
                                SignalArticle(
                                    title = cleanTitle,
                                    summary = cleanSummary,
                                    link = cleanLink,
                                    pubDate = formatPubDate(pubDate),
                                    source = sourceName,
                                    signalScore = tags.size,
                                    matchedTags = tags
                                )
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return articles
    }

    private fun readElementText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text ?: "")
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    private fun skipToEndTag(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
    }

    private fun cleanHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY)
            .toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun formatPubDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss z",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val inputFmt = SimpleDateFormat(pattern, Locale.US)
                val date = inputFmt.parse(trimmed) ?: continue
                val outputFmt = SimpleDateFormat("dd MMM • HH:mm", Locale.getDefault())
                return outputFmt.format(date)
            } catch (_: Exception) {
                // try next format
            }
        }
        return trimmed.take(16)
    }
}
