package com.example.data.transcript

import com.example.data.local.SubtitleCueEntity
import com.example.data.local.SubtitleSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object TranscriptParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(
        rawContent: String,
        episodeId: Long,
        mimeType: String?,
        url: String?
    ): List<SubtitleCueEntity> {
        val trimmed = rawContent.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (trimmed.isBlank()) return emptyList()

        val lowerMime = mimeType?.lowercase().orEmpty()
        val lowerUrl = url?.lowercase().orEmpty()

        return when {
            lowerMime.contains("json") || lowerUrl.endsWith(".json") || trimmed.startsWith("{") || trimmed.startsWith("[") -> {
                parseJsonTranscript(trimmed, episodeId)
            }
            lowerMime.contains("vtt") || lowerUrl.endsWith(".vtt") || trimmed.startsWith("WEBVTT") -> {
                parseSrtOrVtt(trimmed, episodeId)
            }
            lowerMime.contains("srt") || lowerUrl.endsWith(".srt") || trimmed.contains("-->") -> {
                parseSrtOrVtt(trimmed, episodeId)
            }
            else -> parsePlainText(trimmed, episodeId)
        }
    }

    private fun parseSrtOrVtt(content: String, episodeId: Long): List<SubtitleCueEntity> {
        val cues = mutableListOf<SubtitleCueEntity>()
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n")
        val blocks = normalized.split(Regex("\n{2,}"))
        val timeRegex = Regex("""(\d{1,2}:)?\d{1,2}:\d{2}[.,]\d{1,3}\s*-->\s*(\d{1,2}:)?\d{1,2}:\d{2}[.,]\d{1,3}""")

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines[0].startsWith("WEBVTT") || lines[0].startsWith("NOTE")) continue

            val timeLineIndex = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIndex == -1) continue

            val timeLine = lines[timeLineIndex]
            val arrowSplit = timeLine.split("-->")
            if (arrowSplit.size < 2) continue

            val startMs = parseTimestampMs(arrowSplit[0].trim())
            val endPart = arrowSplit[1].trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            val endMs = parseTimestampMs(endPart).coerceAtLeast(startMs + 1_000L)

            val text = lines.drop(timeLineIndex + 1)
                .joinToString(" ")
                .replace(Regex("<[^>]+>"), "")
                .trim()

            if (text.isNotEmpty()) {
                cues += SubtitleCueEntity(
                    episodeId = episodeId,
                    startMs = startMs,
                    endMs = endMs,
                    originalText = text,
                    sourceType = SubtitleSource.RSS_TRANSCRIPT
                )
            }
        }
        return cues
    }

    private fun parseJsonTranscript(content: String, episodeId: Long): List<SubtitleCueEntity> {
        return try {
            val element = json.parseToJsonElement(content)
            val segments: JsonArray = when (element) {
                is JsonObject -> element["segments"]?.jsonArray ?: element["cues"]?.jsonArray ?: return emptyList()
                is JsonArray -> element
                else -> return emptyList()
            }
            segments.mapNotNull { seg ->
                val obj = seg.jsonObject
                val startSec = obj["startTime"]?.jsonPrimitive?.doubleOrNull
                    ?: obj["start"]?.jsonPrimitive?.doubleOrNull
                    ?: return@mapNotNull null
                val endSec = obj["endTime"]?.jsonPrimitive?.doubleOrNull
                    ?: obj["end"]?.jsonPrimitive?.doubleOrNull
                    ?: (startSec + 4.0)
                val body = obj["body"]?.jsonPrimitive?.content
                    ?: obj["text"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                val clean = body.trim()
                if (clean.isEmpty()) return@mapNotNull null
                SubtitleCueEntity(
                    episodeId = episodeId,
                    startMs = (startSec * 1000).toLong(),
                    endMs = (endSec * 1000).toLong().coerceAtLeast((startSec * 1000).toLong() + 800L),
                    originalText = clean,
                    sourceType = SubtitleSource.RSS_TRANSCRIPT
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parsePlainText(content: String, episodeId: Long): List<SubtitleCueEntity> {
        val paragraphs = content.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        var cursorMs = 0L
        return paragraphs.map { line ->
            val duration = (line.length * 75L).coerceIn(2_500L, 12_000L)
            val cue = SubtitleCueEntity(
                episodeId = episodeId,
                startMs = cursorMs,
                endMs = cursorMs + duration,
                originalText = line,
                sourceType = SubtitleSource.RSS_TRANSCRIPT
            )
            cursorMs += duration
            cue
        }
    }

    private fun parseTimestampMs(raw: String): Long {
        val clean = raw.trim().replace(',', '.')
        val parts = clean.split(":")
        return try {
            when (parts.size) {
                3 -> {
                    val h = parts[0].toLong()
                    val m = parts[1].toLong()
                    val sMs = (parts[2].toDouble() * 1000.0).toLong()
                    (h * 3600L + m * 60L) * 1000L + sMs
                }
                2 -> {
                    val m = parts[0].toLong()
                    val sMs = (parts[1].toDouble() * 1000.0).toLong()
                    m * 60_000L + sMs
                }
                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
    }
}
