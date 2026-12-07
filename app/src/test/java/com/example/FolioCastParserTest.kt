package com.example

import com.example.data.local.FeedType
import com.example.data.network.RssXmlParser
import com.example.data.transcript.TranscriptParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FolioCastParserTest {

    @Test
    fun parsePodcastRssWithTranscriptAndEnclosure() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                 xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
                 xmlns:podcast="https://podcastindex.org/namespace/1.0">
              <channel>
                <title>Test Audio Journal</title>
                <description>Deep dives in tech</description>
                <link>https://example.com</link>
                <itunes:image href="https://example.com/cover.jpg" />
                <item>
                  <title>Episode 42: Local AI</title>
                  <guid>ep-42</guid>
                  <pubDate>Tue, 03 Dec 2026 10:00:00 GMT</pubDate>
                  <description><![CDATA[<p>Discussing on-device translation.</p>]]></description>
                  <enclosure url="https://example.com/ep42.mp3" type="audio/mpeg" length="123456" />
                  <itunes:duration>15:30</itunes:duration>
                  <podcast:transcript url="https://example.com/ep42.srt" type="application/x-subrip" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val result = RssXmlParser.parseFeed(xml, "https://example.com/rss.xml")
        assertEquals("Test Audio Journal", result.title)
        assertEquals(FeedType.PODCAST_AUDIO, result.feedType)
        assertEquals(1, result.episodes.size)
        val ep = result.episodes.first()
        assertEquals("Episode 42: Local AI", ep.title)
        assertEquals("https://example.com/ep42.mp3", ep.mediaUrl)
        assertEquals(930_000L, ep.durationMs)
        assertEquals("https://example.com/ep42.srt", ep.transcriptUrl)
    }

    @Test
    fun parseAtomFeedArticles() {
        val atom = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Editorial Notes</title>
              <subtitle>Longform essays</subtitle>
              <entry>
                <title>Paper Aesthetic</title>
                <id>tag:example.com,2026:1</id>
                <link rel="alternate" href="https://example.com/post-1"/>
                <published>2026-12-01T08:00:00Z</published>
                <content type="html">&lt;p&gt;First paragraph.&lt;/p&gt;&lt;p&gt;Second paragraph.&lt;/p&gt;</content>
              </entry>
            </feed>
        """.trimIndent()

        val result = RssXmlParser.parseFeed(atom, "https://example.com/atom.xml")
        assertEquals(FeedType.ARTICLE, result.feedType)
        assertEquals(1, result.articles.size)
        assertTrue(result.articles.first().plainText.contains("First paragraph."))
    }

    @Test
    fun parseSrtAndJsonTranscripts() {
        val srt = """
            1
            00:00:01,500 --> 00:00:04,200
            Welcome to the show.

            2
            00:00:05,000 --> 00:00:08,500
            Today we talk about RSS.
        """.trimIndent()

        val srtCues = TranscriptParser.parse(srt, episodeId = 7L, mimeType = "application/x-subrip", url = "ep.srt")
        assertEquals(2, srtCues.size)
        assertEquals(1500L, srtCues[0].startMs)
        assertEquals("Welcome to the show.", srtCues[0].originalText)

        val jsonTranscript = """
            {"segments":[{"startTime":2.5,"endTime":5.0,"body":"Hello world"}]}
        """.trimIndent()
        val jsonCues = TranscriptParser.parse(jsonTranscript, episodeId = 7L, mimeType = "application/json", url = "ep.json")
        assertEquals(1, jsonCues.size)
        assertEquals(2500L, jsonCues[0].startMs)
        assertEquals("Hello world", jsonCues[0].originalText)
    }
}
