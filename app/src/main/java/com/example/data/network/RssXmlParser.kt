package com.example.data.network

import android.util.Xml
import com.example.data.local.FeedType
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

data class ParsedArticleItem(
    val guid: String,
    val title: String,
    val author: String,
    val link: String,
    val summary: String,
    val contentHtml: String,
    val plainText: String,
    val imageUrl: String?,
    val publishedAt: Long,
    val readingMinutes: Int
)

data class ParsedEpisodeItem(
    val guid: String,
    val title: String,
    val description: String,
    val mediaUrl: String,
    val mimeType: String,
    val isVideo: Boolean,
    val imageUrl: String?,
    val durationMs: Long,
    val publishedAt: Long,
    val transcriptUrl: String?,
    val transcriptType: String?
)

data class ParsedFeedResult(
    val title: String,
    val description: String,
    val siteUrl: String,
    val imageUrl: String?,
    val feedType: String,
    val articles: List<ParsedArticleItem>,
    val episodes: List<ParsedEpisodeItem>
)

data class OpmlOutline(
    val title: String,
    val xmlUrl: String,
    val categoryName: String?
)

object RssXmlParser {

    fun parseFeed(xmlContent: String, sourceUrl: String): ParsedFeedResult {
        val cleaned = xmlContent.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(StringReader(cleaned))
        }

        var rootTag: String? = null
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                rootTag = parser.name?.lowercase(Locale.US)
                break
            }
            eventType = parser.next()
        }

        return when (rootTag) {
            "feed" -> parseAtomFeed(parser, sourceUrl)
            else -> parseRssFeed(parser, sourceUrl)
        }
    }

    private fun parseRssFeed(parser: XmlPullParser, sourceUrl: String): ParsedFeedResult {
        var channelTitle = ""
        var channelDesc = ""
        var channelLink = ""
        var channelImage: String? = null
        var inChannel = false
        var inImage = false

        val articles = mutableListOf<ParsedArticleItem>()
        val episodes = mutableListOf<ParsedEpisodeItem>()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name?.lowercase(Locale.US) ?: ""
                    val ns = parser.namespace?.lowercase(Locale.US) ?: ""
                    when {
                        name == "channel" -> inChannel = true
                        inChannel && name == "item" -> {
                            val item = parseRssItem(parser, channelImage)
                            if (item.enclosureUrl != null) {
                                episodes += ParsedEpisodeItem(
                                    guid = item.guid,
                                    title = item.title,
                                    description = item.plainDescription,
                                    mediaUrl = item.enclosureUrl,
                                    mimeType = item.enclosureType,
                                    isVideo = item.enclosureType.startsWith("video/", ignoreCase = true) ||
                                        item.enclosureUrl.endsWith(".mp4", ignoreCase = true) ||
                                        item.enclosureUrl.endsWith(".m3u8", ignoreCase = true),
                                    imageUrl = item.imageUrl ?: channelImage,
                                    durationMs = item.durationMs,
                                    publishedAt = item.publishedAt,
                                    transcriptUrl = item.transcriptUrl,
                                    transcriptType = item.transcriptType
                                )
                            }
                            if (item.enclosureUrl == null || item.contentHtml.length > 260) {
                                articles += ParsedArticleItem(
                                    guid = item.guid,
                                    title = item.title,
                                    author = item.author,
                                    link = item.link,
                                    summary = item.summary,
                                    contentHtml = item.contentHtml,
                                    plainText = item.plainText,
                                    imageUrl = item.imageUrl ?: channelImage,
                                    publishedAt = item.publishedAt,
                                    readingMinutes = estimateReadingMinutes(item.plainText)
                                )
                            }
                        }
                        inChannel && name == "image" && !ns.contains("itunes") -> inImage = true
                        inImage && name == "url" -> {
                            val imgUrl = safeNextText(parser).trim()
                            if (imgUrl.isNotEmpty() && channelImage == null) channelImage = imgUrl
                        }
                        inChannel && name == "image" && ns.contains("itunes") -> {
                            val href = parser.getAttributeValue(null, "href")?.trim()
                            if (!href.isNullOrEmpty()) channelImage = href
                        }
                        inChannel && name == "title" && !inImage -> {
                            if (channelTitle.isEmpty()) channelTitle = htmlToPlainText(safeNextText(parser))
                        }
                        inChannel && name == "description" && !inImage -> {
                            if (channelDesc.isEmpty()) channelDesc = htmlToPlainText(safeNextText(parser))
                        }
                        inChannel && name == "link" && !inImage -> {
                            if (channelLink.isEmpty()) channelLink = safeNextText(parser).trim()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name?.equals("image", ignoreCase = true) == true) {
                        inImage = false
                    }
                }
            }
            eventType = parser.next()
        }

        val feedType = when {
            episodes.isNotEmpty() && episodes.any { it.isVideo } -> FeedType.PODCAST_VIDEO
            episodes.isNotEmpty() -> FeedType.PODCAST_AUDIO
            else -> FeedType.ARTICLE
        }

        return ParsedFeedResult(
            title = channelTitle.ifBlank { sourceUrl },
            description = channelDesc,
            siteUrl = channelLink.ifBlank { sourceUrl },
            imageUrl = channelImage,
            feedType = feedType,
            articles = articles,
            episodes = episodes
        )
    }

    private data class RawRssItem(
        val guid: String,
        val title: String,
        val author: String,
        val link: String,
        val summary: String,
        val contentHtml: String,
        val plainText: String,
        val plainDescription: String,
        val imageUrl: String?,
        val publishedAt: Long,
        val enclosureUrl: String?,
        val enclosureType: String,
        val durationMs: Long,
        val transcriptUrl: String?,
        val transcriptType: String?
    )

    private fun parseRssItem(parser: XmlPullParser, fallbackImage: String?): RawRssItem {
        var title = ""
        var link = ""
        var guid = ""
        var author = ""
        var descriptionHtml = ""
        var contentEncodedHtml = ""
        var pubDateStr = ""
        var imageUrl: String? = null
        var enclosureUrl: String? = null
        var enclosureType = "audio/mpeg"
        var durationMs = 0L
        var transcriptUrl: String? = null
        var transcriptType: String? = null

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    val name = parser.name?.lowercase(Locale.US) ?: ""
                    val ns = parser.namespace?.lowercase(Locale.US) ?: ""
                    when {
                        name == "title" -> {
                            title = htmlToPlainText(safeNextText(parser))
                            depth--
                        }
                        name == "link" -> {
                            val href = parser.getAttributeValue(null, "href")
                            val text = safeNextText(parser).trim()
                            if (link.isEmpty()) link = href ?: text
                            depth--
                        }
                        name == "guid" -> {
                            guid = safeNextText(parser).trim()
                            depth--
                        }
                        name == "author" || name == "creator" -> {
                            val t = htmlToPlainText(safeNextText(parser))
                            if (t.isNotBlank() && author.isEmpty()) author = t
                            depth--
                        }
                        name == "description" || (name == "summary" && ns.contains("itunes")) -> {
                            val txt = safeNextText(parser)
                            if (descriptionHtml.isEmpty() || name == "description") {
                                descriptionHtml = txt
                            }
                            depth--
                        }
                        name == "encoded" -> {
                            contentEncodedHtml = safeNextText(parser)
                            depth--
                        }
                        name == "pubdate" || name == "date" -> {
                            pubDateStr = safeNextText(parser).trim()
                            depth--
                        }
                        name == "duration" -> {
                            durationMs = parseDurationMs(safeNextText(parser).trim())
                            depth--
                        }
                        name == "enclosure" -> {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            val type = parser.getAttributeValue(null, "type")?.trim() ?: ""
                            if (!url.isNullOrEmpty()) {
                                if (type.startsWith("image/", ignoreCase = true) && imageUrl == null) {
                                    imageUrl = url
                                } else if (enclosureUrl == null) {
                                    enclosureUrl = url
                                    enclosureType = type.ifEmpty { guessMimeFromUrl(url) }
                                }
                            }
                        }
                        name == "content" && ns.contains("media") -> {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            val type = parser.getAttributeValue(null, "type")?.trim() ?: ""
                            val medium = parser.getAttributeValue(null, "medium")?.trim() ?: ""
                            if (!url.isNullOrEmpty()) {
                                if (medium == "image" || type.startsWith("image/")) {
                                    if (imageUrl == null) imageUrl = url
                                } else if ((medium == "audio" || medium == "video" || type.startsWith("audio/") || type.startsWith("video/")) && enclosureUrl == null) {
                                    enclosureUrl = url
                                    enclosureType = type.ifEmpty { guessMimeFromUrl(url) }
                                }
                            }
                        }
                        name == "thumbnail" -> {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            if (!url.isNullOrEmpty() && imageUrl == null) imageUrl = url
                        }
                        name == "image" && ns.contains("itunes") -> {
                            val href = parser.getAttributeValue(null, "href")?.trim()
                            if (!href.isNullOrEmpty()) imageUrl = href
                        }
                        name == "transcript" -> {
                            val url = parser.getAttributeValue(null, "url")?.trim()
                            val type = parser.getAttributeValue(null, "type")?.trim()
                            if (!url.isNullOrEmpty() && transcriptUrl == null) {
                                transcriptUrl = url
                                transcriptType = type
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        val bestHtml = contentEncodedHtml.ifBlank { descriptionHtml }
        val plainText = htmlToPlainText(bestHtml)
        val plainDesc = htmlToPlainText(descriptionHtml).ifBlank { plainText }
        val resolvedImage = imageUrl ?: extractFirstImageUrl(bestHtml) ?: fallbackImage
        val resolvedGuid = guid.ifBlank { link.ifBlank { enclosureUrl ?: "${title}_${pubDateStr}" } }
        val summary = plainDesc.take(180).let { if (plainDesc.length > 180) "$it…" else it }

        return RawRssItem(
            guid = resolvedGuid,
            title = title.ifBlank { "无标题内容" },
            author = author,
            link = link,
            summary = summary,
            contentHtml = bestHtml,
            plainText = plainText.ifBlank { summary },
            plainDescription = plainDesc,
            imageUrl = resolvedImage,
            publishedAt = parseDateMillis(pubDateStr),
            enclosureUrl = enclosureUrl,
            enclosureType = enclosureType,
            durationMs = durationMs,
            transcriptUrl = transcriptUrl,
            transcriptType = transcriptType
        )
    }

    private fun parseAtomFeed(parser: XmlPullParser, sourceUrl: String): ParsedFeedResult {
        var feedTitle = ""
        var feedSubtitle = ""
        var feedLink = ""
        var feedImage: String? = null

        val articles = mutableListOf<ParsedArticleItem>()
        val episodes = mutableListOf<ParsedEpisodeItem>()

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                when (parser.name?.lowercase(Locale.US)) {
                    "title" -> if (feedTitle.isEmpty()) feedTitle = htmlToPlainText(safeNextText(parser))
                    "subtitle" -> if (feedSubtitle.isEmpty()) feedSubtitle = htmlToPlainText(safeNextText(parser))
                    "logo", "icon" -> {
                        val img = safeNextText(parser).trim()
                        if (img.isNotEmpty() && feedImage == null) feedImage = img
                    }
                    "link" -> {
                        val rel = parser.getAttributeValue(null, "rel") ?: "alternate"
                        val href = parser.getAttributeValue(null, "href")?.trim()
                        if (rel == "alternate" && !href.isNullOrEmpty() && feedLink.isEmpty()) {
                            feedLink = href
                        }
                    }
                    "entry" -> {
                        val entry = parseAtomEntry(parser, feedImage)
                        if (entry.enclosureUrl != null) {
                            episodes += ParsedEpisodeItem(
                                guid = entry.guid,
                                title = entry.title,
                                description = entry.plainDescription,
                                mediaUrl = entry.enclosureUrl,
                                mimeType = entry.enclosureType,
                                isVideo = entry.enclosureType.startsWith("video/", ignoreCase = true),
                                imageUrl = entry.imageUrl ?: feedImage,
                                durationMs = 0L,
                                publishedAt = entry.publishedAt,
                                transcriptUrl = null,
                                transcriptType = null
                            )
                        }
                        if (entry.enclosureUrl == null || entry.contentHtml.length > 260) {
                            articles += ParsedArticleItem(
                                guid = entry.guid,
                                title = entry.title,
                                author = entry.author,
                                link = entry.link,
                                summary = entry.summary,
                                contentHtml = entry.contentHtml,
                                plainText = entry.plainText,
                                imageUrl = entry.imageUrl ?: feedImage,
                                publishedAt = entry.publishedAt,
                                readingMinutes = estimateReadingMinutes(entry.plainText)
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        val feedType = when {
            episodes.isNotEmpty() && episodes.any { it.isVideo } -> FeedType.PODCAST_VIDEO
            episodes.isNotEmpty() -> FeedType.PODCAST_AUDIO
            else -> FeedType.ARTICLE
        }

        return ParsedFeedResult(
            title = feedTitle.ifBlank { sourceUrl },
            description = feedSubtitle,
            siteUrl = feedLink.ifBlank { sourceUrl },
            imageUrl = feedImage,
            feedType = feedType,
            articles = articles,
            episodes = episodes
        )
    }

    private fun parseAtomEntry(parser: XmlPullParser, fallbackImage: String?): RawRssItem {
        var title = ""
        var id = ""
        var link = ""
        var author = ""
        var summaryHtml = ""
        var contentHtml = ""
        var dateStr = ""
        var enclosureUrl: String? = null
        var enclosureType = "audio/mpeg"

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.name?.lowercase(Locale.US)) {
                        "title" -> {
                            title = htmlToPlainText(safeNextText(parser))
                            depth--
                        }
                        "id" -> {
                            id = safeNextText(parser).trim()
                            depth--
                        }
                        "name" -> {
                            val name = htmlToPlainText(safeNextText(parser))
                            if (name.isNotBlank() && author.isEmpty()) author = name
                            depth--
                        }
                        "summary" -> {
                            summaryHtml = safeNextText(parser)
                            depth--
                        }
                        "content" -> {
                            contentHtml = safeNextText(parser)
                            depth--
                        }
                        "published", "updated" -> {
                            val dt = safeNextText(parser).trim()
                            if (dateStr.isEmpty() || parser.name.equals("published", ignoreCase = true)) {
                                dateStr = dt
                            }
                            depth--
                        }
                        "link" -> {
                            val rel = parser.getAttributeValue(null, "rel") ?: "alternate"
                            val href = parser.getAttributeValue(null, "href")?.trim()
                            val type = parser.getAttributeValue(null, "type")?.trim() ?: ""
                            if (!href.isNullOrEmpty()) {
                                if (rel == "enclosure" && enclosureUrl == null) {
                                    enclosureUrl = href
                                    enclosureType = type.ifEmpty { guessMimeFromUrl(href) }
                                } else if (rel == "alternate" && link.isEmpty()) {
                                    link = href
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        val bestHtml = contentHtml.ifBlank { summaryHtml }
        val plain = htmlToPlainText(bestHtml)
        val summary = htmlToPlainText(summaryHtml).ifBlank { plain }.take(180)
        return RawRssItem(
            guid = id.ifBlank { link.ifBlank { "${title}_$dateStr" } },
            title = title.ifBlank { "无标题文章" },
            author = author,
            link = link,
            summary = summary,
            contentHtml = bestHtml,
            plainText = plain,
            plainDescription = plain,
            imageUrl = extractFirstImageUrl(bestHtml) ?: fallbackImage,
            publishedAt = parseDateMillis(dateStr),
            enclosureUrl = enclosureUrl,
            enclosureType = enclosureType,
            durationMs = 0L,
            transcriptUrl = null,
            transcriptType = null
        )
    }

    fun parseOpml(opmlContent: String): List<OpmlOutline> {
        val outlines = mutableListOf<OpmlOutline>()
        val parser = Xml.newPullParser().apply {
            setInput(StringReader(opmlContent.trimStart('\uFEFF')))
        }
        val categoryStack = ArrayDeque<String>()
        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name.equals("outline", ignoreCase = true)) {
                        val xmlUrl = parser.getAttributeValue(null, "xmlUrl")?.trim()
                        val title = parser.getAttributeValue(null, "title")?.trim()
                            ?: parser.getAttributeValue(null, "text")?.trim()
                            ?: ""
                        if (!xmlUrl.isNullOrEmpty()) {
                            outlines += OpmlOutline(
                                title = title.ifBlank { xmlUrl },
                                xmlUrl = xmlUrl,
                                categoryName = categoryStack.lastOrNull()
                            )
                        } else if (title.isNotEmpty()) {
                            categoryStack.addLast(title)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("outline", ignoreCase = true) && categoryStack.isNotEmpty()) {
                        // Only pop if this closing tag belonged to a folder outline; approximate safely
                        if (parser.depth <= 3) categoryStack.removeLastOrNull()
                    }
                }
            }
            eventType = parser.next()
        }
        return outlines
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            if (parser.next() == XmlPullParser.TEXT) {
                val res = parser.text ?: ""
                parser.nextTag()
                res
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun htmlToPlainText(raw: String): String {
        if (raw.isBlank()) return ""
        val withBreaks = raw
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|h[1-6]|blockquote)>"), "\n\n")
            .replace(Regex("(?i)<li[^>]*>"), "• ")
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<[^>]+>"), "")
        return decodeHtmlEntities(withBreaks)
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")
    }

    private fun extractFirstImageUrl(html: String): String? {
        val match = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
        return match?.groupValues?.getOrNull(1)?.takeIf { it.startsWith("http") }
    }

    private fun guessMimeFromUrl(url: String): String {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.contains(".mp4") -> "video/mp4"
            lower.contains(".m3u8") -> "application/x-mpegURL"
            lower.contains(".m4a") -> "audio/mp4"
            lower.contains(".ogg") || lower.contains(".opus") -> "audio/ogg"
            else -> "audio/mpeg"
        }
    }

    private fun estimateReadingMinutes(text: String): Int {
        if (text.isBlank()) return 1
        val cjkCount = text.count { it.code in 0x4E00..0x9FFF }
        val wordCount = text.split(Regex("\\s+")).count { it.isNotBlank() }
        val minutes = if (cjkCount > wordCount) cjkCount / 320 else wordCount / 200
        return max(1, minutes)
    }

    fun parseDurationMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        raw.toLongOrNull()?.let { return it * 1000L }
        val parts = raw.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            else -> 0L
        }
    }

    fun parseDateMillis(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss z",
            "dd MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val date = sdf.parse(raw.trim())
                if (date != null) return date.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }
}
