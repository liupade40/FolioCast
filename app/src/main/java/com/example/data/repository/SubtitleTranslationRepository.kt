package com.example.data.repository

import android.content.Context
import com.example.data.local.FolioCastDatabase
import com.example.data.local.SubtitleCueEntity
import com.example.data.local.SubtitleSource
import com.example.data.transcript.TranscriptParser
import com.example.media.MediaDownloadContainer
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Request
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class SupportedLanguage(
    val code: String,
    val displayName: String
)

class SubtitleTranslationRepository(
    context: Context,
    private val database: FolioCastDatabase
) {
    private val cueDao = database.subtitleCueDao()
    private val episodeDao = database.episodeDao()
    private val articleDao = database.articleDao()
    private val httpClient = MediaDownloadContainer.getOkHttpClient()
    private val modelManager by lazy { RemoteModelManager.getInstance() }
    private val languageIdentifier by lazy { LanguageIdentification.getClient() }

    val supportedLanguages = listOf(
        SupportedLanguage(TranslateLanguage.CHINESE, "简体中文"),
        SupportedLanguage(TranslateLanguage.ENGLISH, "English"),
        SupportedLanguage(TranslateLanguage.JAPANESE, "日本語"),
        SupportedLanguage(TranslateLanguage.KOREAN, "한국어"),
        SupportedLanguage(TranslateLanguage.FRENCH, "Français"),
        SupportedLanguage(TranslateLanguage.GERMAN, "Deutsch"),
        SupportedLanguage(TranslateLanguage.SPANISH, "Español")
    )

    fun observeCues(episodeId: Long): Flow<List<SubtitleCueEntity>> {
        return cueDao.observeCuesForEpisode(episodeId)
    }

    suspend fun loadRssTranscriptIfAvailable(episodeId: Long): Result<Int> = withContext(Dispatchers.IO) {
        val episode = episodeDao.getById(episodeId)
            ?: return@withContext Result.failure(IllegalStateException("未找到剧集记录"))
        val transcriptUrl = episode.transcriptUrl
            ?: return@withContext Result.success(0)

        return@withContext try {
            val request = Request.Builder().url(transcriptUrl).build()
            val body = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("字幕下载失败 (HTTP ${resp.code})")
                }
                resp.body?.string().orEmpty()
            }
            val cues = TranscriptParser.parse(
                rawContent = body,
                episodeId = episodeId,
                mimeType = episode.transcriptType,
                url = transcriptUrl
            )
            if (cues.isNotEmpty()) {
                cueDao.replaceCuesForEpisode(episodeId, SubtitleSource.RSS_TRANSCRIPT, cues)
                episodeDao.setTranscriptLoaded(episodeId, true)
            }
            Result.success(cues.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun recordEmbeddedTrackCue(episodeId: Long, positionMs: Long, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val existing = cueDao.getCuesOnce(episodeId)
        val duplicate = existing.any {
            it.sourceType == SubtitleSource.EMBEDDED_TRACK &&
                it.originalText == clean &&
                kotlin.math.abs(it.startMs - positionMs) < 2_000L
        }
        if (!duplicate) {
            cueDao.insert(
                SubtitleCueEntity(
                    episodeId = episodeId,
                    startMs = positionMs.coerceAtLeast(0L),
                    endMs = positionMs.coerceAtLeast(0L) + 4_000L,
                    originalText = clean,
                    sourceType = SubtitleSource.EMBEDDED_TRACK
                )
            )
        }
    }

    suspend fun saveRecognizedCue(episodeId: Long, startMs: Long, endMs: Long, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        cueDao.insert(
            SubtitleCueEntity(
                episodeId = episodeId,
                startMs = startMs.coerceAtLeast(0L),
                endMs = endMs.coerceAtLeast(startMs + 1_200L),
                originalText = clean,
                sourceType = SubtitleSource.ON_DEVICE_ASR
            )
        )
    }

    suspend fun getDownloadedLanguageCodes(): Set<String> = withContext(Dispatchers.IO) {
        runCatching {
            val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).awaitTask()
            models.map { it.language }.toSet()
        }.getOrDefault(emptySet())
    }

    suspend fun downloadLanguageModel(langCode: String, wifiOnly: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(langCode).build()
            val conditions = DownloadConditions.Builder().apply {
                if (wifiOnly) requireWifi()
            }.build()
            modelManager.download(model, conditions).awaitTask()
            Unit
        }
    }

    suspend fun deleteLanguageModel(langCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val model = TranslateRemoteModel.Builder(langCode).build()
            modelManager.deleteDownloadedModel(model).awaitTask()
            Unit
        }
    }

    suspend fun translateEpisodeCues(
        episodeId: Long,
        targetLangCode: String,
        wifiOnly: Boolean,
        onProgress: (translated: Int, total: Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        val cues = cueDao.getCuesOnce(episodeId)
        if (cues.isEmpty()) return@withContext Result.success(0)

        val pending = cues.filter { it.translatedText.isNullOrBlank() }
        if (pending.isEmpty()) return@withContext Result.success(cues.size)

        val sampleText = cues.take(8).joinToString(" ") { it.originalText }
        val sourceLang = detectLanguageOrFallback(sampleText, targetLangCode)
        if (sourceLang == targetLangCode) {
            return@withContext Result.success(0)
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLang)
            .setTargetLanguage(targetLangCode)
            .build()
        val translator = Translation.getClient(options)

        return@withContext try {
            val conditions = DownloadConditions.Builder().apply {
                if (wifiOnly) requireWifi()
            }.build()
            translator.downloadModelIfNeeded(conditions).awaitTask()

            var done = 0
            for (cue in pending) {
                val translated = translator.translate(cue.originalText).awaitTask()
                cueDao.updateTranslation(cue.id, translated)
                done++
                onProgress(done, pending.size)
            }
            Result.success(done)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            translator.close()
        }
    }

    suspend fun translateArticle(
        articleId: Long,
        title: String,
        plainText: String,
        targetLangCode: String,
        wifiOnly: Boolean
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val sample = "$title ${plainText.take(300)}"
        val sourceLang = detectLanguageOrFallback(sample, targetLangCode)
        if (sourceLang == targetLangCode) {
            return@withContext Result.failure(IllegalStateException("文章语言与目标语言相同，无需翻译"))
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLang)
            .setTargetLanguage(targetLangCode)
            .build()
        val translator = Translation.getClient(options)

        return@withContext try {
            val conditions = DownloadConditions.Builder().apply {
                if (wifiOnly) requireWifi()
            }.build()
            translator.downloadModelIfNeeded(conditions).awaitTask()

            val translatedTitle = translator.translate(title).awaitTask()
            val paragraphs = plainText.split(Regex("\n{2,}"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val translatedParagraphs = paragraphs.map { para ->
                if (para.length <= 800) {
                    translator.translate(para).awaitTask()
                } else {
                    val sb = StringBuilder()
                    for (chunk in para.chunked(750)) {
                        sb.append(translator.translate(chunk).awaitTask())
                    }
                    sb.toString()
                }
            }
            val joined = translatedParagraphs.joinToString("\n\n")
            articleDao.saveTranslation(articleId, translatedTitle, joined)
            Result.success(translatedTitle to joined)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            translator.close()
        }
    }

    private suspend fun detectLanguageOrFallback(text: String, targetLangCode: String): String {
        val detected = runCatching {
            languageIdentifier.identifyLanguage(text.take(400)).awaitTask()
        }.getOrNull()
        val mapped = TranslateLanguage.fromLanguageTag(detected ?: "")
        return when {
            mapped != null && TranslateLanguage.getAllLanguages().contains(mapped) -> mapped
            targetLangCode == TranslateLanguage.CHINESE -> TranslateLanguage.ENGLISH
            else -> TranslateLanguage.CHINESE
        }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            cont.cancel()
        }
    }
}
