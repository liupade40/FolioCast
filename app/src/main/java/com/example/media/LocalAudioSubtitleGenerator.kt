package com.example.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.example.data.local.SubtitleCueEntity
import com.example.data.local.SubtitleSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

data class AsrModelSpec(
    val langCode: String,
    val displayName: String,
    val sizeLabel: String,
    val downloadUrl: String
)

data class SubtitleGenerationState(
    val isGenerating: Boolean = false,
    val activeEpisodeId: Long? = null,
    val progress: Float = 0f,
    val statusText: String = "",
    val downloadingModelLang: String? = null,
    val modelDownloadProgress: Float = 0f,
    val installedModelLangs: Set<String> = emptySet(),
    val errorMessage: String? = null
)

@OptIn(UnstableApi::class)
class LocalAudioSubtitleGenerator(
    private val context: Context
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private var generationJob: Job? = null

    val supportedModels = listOf(
        AsrModelSpec(
            langCode = "en",
            displayName = "英语识别模型 (English)",
            sizeLabel = "约 40 MB",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        ),
        AsrModelSpec(
            langCode = "zh",
            displayName = "中文识别模型 (简体中文)",
            sizeLabel = "约 42 MB",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip"
        ),
        AsrModelSpec(
            langCode = "ja",
            displayName = "日语识别模型 (日本語)",
            sizeLabel = "约 48 MB",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip"
        )
    )

    private val _state = MutableStateFlow(
        SubtitleGenerationState(installedModelLangs = scanInstalledModels())
    )
    val state: StateFlow<SubtitleGenerationState> = _state.asStateFlow()

    private fun modelsRootDir(): File {
        val dir = File(appContext.filesDir, "vosk_models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun modelDir(langCode: String): File = File(modelsRootDir(), langCode)

    fun isModelInstalled(langCode: String): Boolean {
        val dir = modelDir(langCode)
        return dir.exists() && File(dir, "am/final.mdl").exists()
    }

    private fun scanInstalledModels(): Set<String> {
        return supportedModels.map { it.langCode }.filter { isModelInstalled(it) }.toSet()
    }

    fun refreshInstalledModels() {
        _state.update { it.copy(installedModelLangs = scanInstalledModels()) }
    }

    suspend fun downloadModel(langCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        val spec = supportedModels.firstOrNull { it.langCode == langCode }
            ?: return@withContext Result.failure(IllegalArgumentException("不支持的识别语种"))

        if (isModelInstalled(langCode)) {
            refreshInstalledModels()
            return@withContext Result.success(Unit)
        }

        _state.update {
            it.copy(
                downloadingModelLang = langCode,
                modelDownloadProgress = 0f,
                errorMessage = null
            )
        }

        val tempDir = File(modelsRootDir(), "${langCode}_tmp").apply {
            deleteRecursively()
            mkdirs()
        }
        val targetDir = modelDir(langCode)

        return@withContext try {
            val request = Request.Builder().url(spec.downloadUrl).build()
            MediaDownloadContainer.getOkHttpClient().newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("模型下载失败 (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("模型响应为空")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L

                val zipFile = File(tempDir, "model.zip")
                body.byteStream().use { input ->
                    FileOutputStream(zipFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                _state.update {
                                    it.copy(modelDownloadProgress = (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 0.85f))
                                }
                            }
                        }
                    }
                }

                _state.update { it.copy(modelDownloadProgress = 0.9f) }
                unzipStrippingTopFolder(zipFile, tempDir)
                zipFile.delete()

                if (!File(tempDir, "am/final.mdl").exists()) {
                    throw IllegalStateException("解压后的模型文件不完整")
                }

                targetDir.deleteRecursively()
                if (!tempDir.renameTo(targetDir)) {
                    tempDir.copyRecursively(targetDir, overwrite = true)
                    tempDir.deleteRecursively()
                }
            }
            refreshInstalledModels()
            _state.update { it.copy(downloadingModelLang = null, modelDownloadProgress = 1f) }
            Result.success(Unit)
        } catch (e: Exception) {
            tempDir.deleteRecursively()
            _state.update {
                it.copy(
                    downloadingModelLang = null,
                    modelDownloadProgress = 0f,
                    errorMessage = e.localizedMessage ?: "离线识别模型下载失败"
                )
            }
            Result.failure(e)
        }
    }

    fun deleteModel(langCode: String) {
        modelDir(langCode).deleteRecursively()
        refreshInstalledModels()
    }

    fun startGeneratingSubtitles(
        episodeId: Long,
        mediaUrl: String,
        langCode: String,
        onPrepareEpisodeCues: suspend () -> Unit,
        onCueGenerated: suspend (SubtitleCueEntity) -> Unit,
        onCompleted: suspend (cueCount: Int) -> Unit
    ) {
        generationJob?.cancel()
        generationJob = scope.launch {
            try {
                if (!isModelInstalled(langCode)) {
                    _state.update {
                        it.copy(
                            isGenerating = true,
                            activeEpisodeId = episodeId,
                            progress = 0f,
                            statusText = "正在下载离线语音识别模型…",
                            errorMessage = null
                        )
                    }
                    val dlRes = downloadModel(langCode)
                    if (dlRes.isFailure) {
                        _state.update {
                            it.copy(
                                isGenerating = false,
                                activeEpisodeId = null,
                                statusText = "",
                                errorMessage = dlRes.exceptionOrNull()?.localizedMessage ?: "模型下载失败"
                            )
                        }
                        return@launch
                    }
                }

                _state.update {
                    it.copy(
                        isGenerating = true,
                        activeEpisodeId = episodeId,
                        progress = 0.02f,
                        statusText = "正在初始化本地模型并读取音频…",
                        errorMessage = null
                    )
                }

                onPrepareEpisodeCues()

                LibVosk.setLogLevel(LogLevel.WARNINGS)
                val model = Model(modelDir(langCode).absolutePath)
                var recognizer: Recognizer? = null
                var generatedCount = 0

                try {
                    recognizer = Recognizer(model, TARGET_SAMPLE_RATE.toFloat()).apply {
                        setWords(true)
                    }

                    decodeAndRecognize(
                        mediaUrl = mediaUrl,
                        recognizer = recognizer,
                        episodeId = episodeId,
                        onProgress = { pct ->
                            _state.update {
                                it.copy(
                                    progress = pct.coerceIn(0.02f, 0.99f),
                                    statusText = "正在直接解码音频识别字幕 ${(pct * 100).toInt()}%"
                                )
                            }
                        },
                        onCue = { cue ->
                            generatedCount++
                            onCueGenerated(cue)
                        }
                    )

                    // Flush remaining tail audio in Vosk
                    val finalJson = recognizer.finalResult
                    val tailCues = parseVoskResultToCues(finalJson, episodeId)
                    for (cue in tailCues) {
                        generatedCount++
                        onCueGenerated(cue)
                    }

                    _state.update {
                        it.copy(
                            isGenerating = false,
                            activeEpisodeId = null,
                            progress = 1f,
                            statusText = ""
                        )
                    }
                    onCompleted(generatedCount)
                } finally {
                    runCatching { recognizer?.close() }
                    runCatching { model.close() }
                }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        isGenerating = false,
                        activeEpisodeId = null,
                        progress = 0f,
                        statusText = ""
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isGenerating = false,
                        activeEpisodeId = null,
                        progress = 0f,
                        statusText = "",
                        errorMessage = e.localizedMessage ?: "音频字幕解码失败"
                    )
                }
            }
        }
    }

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
        _state.update {
            it.copy(
                isGenerating = false,
                activeEpisodeId = null,
                progress = 0f,
                statusText = ""
            )
        }
    }

    private suspend fun decodeAndRecognize(
        mediaUrl: String,
        recognizer: Recognizer,
        episodeId: Long,
        onProgress: (Float) -> Unit,
        onCue: suspend (SubtitleCueEntity) -> Unit
    ) = withContext(Dispatchers.IO) {
        val dataSourceFactory = MediaDownloadContainer.getReadOnlyCacheDataSourceFactory(appContext)
        val mediaDataSource = CacheDataSourceMediaDataSource(dataSourceFactory, Uri.parse(mediaUrl))
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(mediaDataSource)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex == -1 || audioFormat == null) {
                throw IllegalStateException("未在媒体文件中检测到音轨")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = audioFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("音频编码格式未知")
            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44_100
            var channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val pcmAccumulator = ByteArrayOutputStream(8192)
            var lastProgressReportTime = 0L

            while (!outputDone) {
                ensureActive()

                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inputIndex, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val chunk = ByteArray(bufferInfo.size)
                            outputBuffer.get(chunk)

                            val mono16k = convertPcmTo16kMono(chunk, sampleRate, channelCount)
                            if (mono16k.isNotEmpty()) {
                                pcmAccumulator.write(mono16k)
                                if (pcmAccumulator.size() >= 4096) {
                                    val bytes = pcmAccumulator.toByteArray()
                                    pcmAccumulator.reset()
                                    if (recognizer.acceptWaveForm(bytes, bytes.size)) {
                                        val cues = parseVoskResultToCues(recognizer.result, episodeId)
                                        for (cue in cues) onCue(cue)
                                    }
                                }
                            }

                            val now = System.currentTimeMillis()
                            if (durationUs > 0L && now - lastProgressReportTime > 350L) {
                                lastProgressReportTime = now
                                val pct = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat())
                                onProgress(pct)
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (pcmAccumulator.size() > 0) {
                val tail = pcmAccumulator.toByteArray()
                if (recognizer.acceptWaveForm(tail, tail.size)) {
                    val cues = parseVoskResultToCues(recognizer.result, episodeId)
                    for (cue in cues) onCue(cue)
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { mediaDataSource.close() }
        }
    }

    private fun convertPcmTo16kMono(
        pcm16Bytes: ByteArray,
        sourceSampleRate: Int,
        channelCount: Int
    ): ByteArray {
        if (pcm16Bytes.size < 2 || channelCount <= 0 || sourceSampleRate <= 0) return ByteArray(0)
        val totalSamples = pcm16Bytes.size / 2
        val frameCount = totalSamples / channelCount
        if (frameCount == 0) return ByteArray(0)

        val shortBuf = java.nio.ByteBuffer.wrap(pcm16Bytes)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        val monoSamples = FloatArray(frameCount)
        for (i in 0 until frameCount) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                sum += shortBuf.get(i * channelCount + ch).toFloat()
            }
            monoSamples[i] = sum / channelCount
        }

        val ratio = sourceSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
        val outCount = ((frameCount / ratio).toInt()).coerceAtLeast(1)
        val outBytes = ByteArray(outCount * 2)
        for (i in 0 until outCount) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, frameCount - 1)
            val idx1 = (idx0 + 1).coerceIn(0, frameCount - 1)
            val frac = (srcPos - idx0).toFloat()
            val interpolated = monoSamples[idx0] + (monoSamples[idx1] - monoSamples[idx0]) * frac
            val sample = interpolated.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            outBytes[i * 2] = (sample.toInt() and 0xFF).toByte()
            outBytes[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
        }
        return outBytes
    }

    private fun parseVoskResultToCues(rawJson: String, episodeId: Long): List<SubtitleCueEntity> {
        return try {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            val text = obj["text"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (text.isEmpty()) return emptyList()

            val wordsArr = obj["result"]?.jsonArray
            if (wordsArr == null || wordsArr.isEmpty()) {
                return emptyList()
            }

            // Group words into natural subtitle lines (<= 16 words or <= 7 seconds)
            val cues = mutableListOf<SubtitleCueEntity>()
            var chunkStartMs = -1L
            var chunkEndMs = 0L
            val chunkWords = mutableListOf<String>()

            for (w in wordsArr) {
                val wObj = w.jsonObject
                val word = wObj["word"]?.jsonPrimitive?.content?.trim().orEmpty()
                val startSec = wObj["start"]?.jsonPrimitive?.doubleOrNull ?: continue
                val endSec = wObj["end"]?.jsonPrimitive?.doubleOrNull ?: (startSec + 0.4)
                if (word.isEmpty()) continue

                val wStartMs = (startSec * 1000.0).toLong()
                val wEndMs = (endSec * 1000.0).toLong().coerceAtLeast(wStartMs + 200L)

                if (chunkStartMs < 0L) chunkStartMs = wStartMs
                chunkWords += word
                chunkEndMs = wEndMs

                val elapsed = chunkEndMs - chunkStartMs
                if (chunkWords.size >= 14 || elapsed >= 6_500L) {
                    cues += SubtitleCueEntity(
                        episodeId = episodeId,
                        startMs = chunkStartMs,
                        endMs = chunkEndMs,
                        originalText = joinTokensSmartly(chunkWords),
                        sourceType = SubtitleSource.ON_DEVICE_ASR
                    )
                    chunkWords.clear()
                    chunkStartMs = -1L
                }
            }

            if (chunkWords.isNotEmpty() && chunkStartMs >= 0L) {
                cues += SubtitleCueEntity(
                    episodeId = episodeId,
                    startMs = chunkStartMs,
                    endMs = chunkEndMs.coerceAtLeast(chunkStartMs + 800L),
                    originalText = joinTokensSmartly(chunkWords),
                    sourceType = SubtitleSource.ON_DEVICE_ASR
                )
            }
            cues
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun joinTokensSmartly(tokens: List<String>): String {
        if (tokens.isEmpty()) return ""
        val cjkCount = tokens.count { tok -> tok.any { it.code in 0x4E00..0x9FFF || it.code in 0x3040..0x30FF } }
        return if (cjkCount > tokens.size / 2) {
            tokens.joinToString("")
        } else {
            tokens.joinToString(" ")
        }
    }

    private fun unzipStrippingTopFolder(zipFile: File, destDir: File) {
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val rawName = entry.name
                val slashIdx = rawName.indexOf('/')
                val relPath = if (slashIdx >= 0) rawName.substring(slashIdx + 1) else rawName
                if (relPath.isNotBlank()) {
                    val outFile = File(destDir, relPath)
                    // Zip-slip guard
                    if (!outFile.canonicalPath.startsWith(destDir.canonicalPath)) {
                        throw SecurityException("非法压缩包路径")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            zis.copyTo(fos)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private class CacheDataSourceMediaDataSource(
        private val dataSourceFactory: DataSource.Factory,
        private val uri: Uri
    ) : MediaDataSource() {

        private var dataSource: DataSource? = null
        private var currentPosition: Long = 0L
        private var cachedTotalSize: Long = Long.MIN_VALUE

        @Synchronized
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (dataSource == null || position != currentPosition) {
                reopenAt(position)
            }
            val ds = dataSource ?: return -1
            val read = ds.read(buffer, offset, size)
            if (read == C.RESULT_END_OF_INPUT || read < 0) {
                return -1
            }
            currentPosition += read
            return read
        }

        @Synchronized
        override fun getSize(): Long {
            if (cachedTotalSize == Long.MIN_VALUE) {
                reopenAt(0L)
            }
            return cachedTotalSize
        }

        private fun reopenAt(position: Long) {
            runCatching { dataSource?.close() }
            val ds = dataSourceFactory.createDataSource()
            val spec = DataSpec.Builder()
                .setUri(uri)
                .setPosition(position)
                .build()
            val length = ds.open(spec)
            if (cachedTotalSize == Long.MIN_VALUE) {
                cachedTotalSize = if (length == C.LENGTH_UNSET.toLong() || length < 0L) -1L else position + length
            }
            dataSource = ds
            currentPosition = position
        }

        @Synchronized
        override fun close() {
            runCatching { dataSource?.close() }
            dataSource = null
        }
    }

    companion object {
        private const val TARGET_SAMPLE_RATE = 16_000
    }
}
