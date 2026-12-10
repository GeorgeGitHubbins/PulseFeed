package com.george.pulsefeed

import android.util.Xml
import androidx.core.text.HtmlCompat
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

data class FeedSource(
    val label: String,
    val sourceName: String,
    val url: String
)

data class NewsArticle(
    val title: String,
    val summary: String,
    val link: String,
    val pubDate: String,
    val source: String
)

object RssFetcher {

    val feeds = listOf(
        FeedSource("Top Stories", "BBC News", "https://feeds.bbci.co.uk/news/rss.xml"),
        FeedSource("World", "BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml"),
        FeedSource("Tech", "BBC Tech", "https://feeds.bbci.co.uk/news/technology/rss.xml"),
        FeedSource("Science", "BBC Science", "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml"),
        FeedSource("Hacker News", "Hacker News", "https://hnrss.org/frontpage")
    )

    fun fetch(source: FeedSource): List<NewsArticle> {
        val connection = (URL(source.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PulseFeed/1.0 (Android)")
        }

        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code from ${source.sourceName}")
            }
            connection.inputStream.use { stream ->
                parseRss(stream, source.sourceName)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseRss(stream: InputStream, sourceName: String): List<NewsArticle> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(stream, null)

        val articles = mutableListOf<NewsArticle>()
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
                            "title" -> title = readText(parser)
                            "description", "summary" -> description = readText(parser)
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                link = if (!href.isNullOrBlank()) href else readText(parser)
                            }
                            "pubdate", "published", "updated" -> pubDate = readText(parser)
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
                            articles.add(
                                NewsArticle(
                                    title = cleanTitle,
                                    summary = cleanSummary,
                                    link = cleanLink,
                                    pubDate = formatPubDate(pubDate),
                                    source = sourceName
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

    private fun readText(parser: XmlPullParser): String {
        var result = ""
        if (parser.next() == XmlPullParser.TEXT) {
            result = parser.text ?: ""
            parser.nextTag()
        }
        return result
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
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            try {
                val inputFmt = SimpleDateFormat(pattern, Locale.US)
                val date = inputFmt.parse(trimmed) ?: continue
                val outputFmt = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                return outputFmt.format(date)
            } catch (_: Exception) {
                // try next format
            }
        }
        return trimmed.take(16)
    }
}
