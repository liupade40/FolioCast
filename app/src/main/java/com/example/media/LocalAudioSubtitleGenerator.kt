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
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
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
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

enum class AsrEngine {
    SHERPA_SENSE_VOICE,
    VOSK
}

data class AsrModelSpec(
    val langCode: String,
    val displayName: String,
    val subtitle: String,
    val sizeLabel: String,
    val downloadUrl: String,
    val engine: AsrEngine,
    val vadDownloadUrl: String? = null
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
            langCode = "sensevoice",
            displayName = "SenseVoice 高精度多语种 (推荐)",
            subtitle = "中/英/日/韩/粤混说 · 自带标点 · 智能停顿断句",
            sizeLabel = "约 156 MB",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
            engine = AsrEngine.SHERPA_SENSE_VOICE
        ),
        AsrModelSpec(
            langCode = "en",
            displayName = "Vosk 轻量英语模型",
            subtitle = "无标点 · 占用极低，适合老旧低配设备",
            sizeLabel = "约 40 MB",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
            engine = AsrEngine.VOSK
        ),
        AsrModelSpec(
            langCode = "zh",
            displayName = "Vosk 轻量中文模型",
            subtitle = "无标点 · 占用极低，适合老旧低配设备",
            sizeLabel = "约 42 MB",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip",
            engine = AsrEngine.VOSK
        ),
        AsrModelSpec(
            langCode = "ja",
            displayName = "Vosk 轻量日语模型",
            subtitle = "无标点 · 占用极低，适合老旧低配设备",
            sizeLabel = "约 48 MB",
            downloadUrl = "https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip",
            engine = AsrEngine.VOSK
        )
    )

    private val _state = MutableStateFlow(
        SubtitleGenerationState(installedModelLangs = scanInstalledModels())
    )
    val state: StateFlow<SubtitleGenerationState> = _state.asStateFlow()

    private fun modelsRootDir(): File {
        val dir = File(appContext.filesDir, "asr_models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun legacyVoskRootDir(): File = File(appContext.filesDir, "vosk_models")

    private fun modelDir(langCode: String): File {
        val primary = File(modelsRootDir(), langCode)
        if (primary.exists()) return primary
        val legacy = File(legacyVoskRootDir(), langCode)
        if (legacy.exists()) return legacy
        return primary
    }

    fun isModelInstalled(langCode: String): Boolean {
        val spec = supportedModels.firstOrNull { it.langCode == langCode } ?: return false
        val dir = modelDir(langCode)
        if (!dir.exists()) return false
        return when (spec.engine) {
            AsrEngine.SHERPA_SENSE_VOICE -> {
                File(dir, "model.int8.onnx").exists() && File(dir, "tokens.txt").exists()
            }
            AsrEngine.VOSK -> {
                File(dir, "am/final.mdl").exists()
            }
        }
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
        val targetDir = File(modelsRootDir(), langCode)

        return@withContext try {
            when (spec.engine) {
                AsrEngine.SHERPA_SENSE_VOICE -> {
                    val archiveFile = File(tempDir, "sensevoice.tar.bz2")
                    downloadFile(spec.downloadUrl, archiveFile) { pct ->
                        _state.update { it.copy(modelDownloadProgress = (pct * 0.85f).coerceIn(0f, 0.85f)) }
                    }

                    _state.update { it.copy(modelDownloadProgress = 0.9f) }
                    extractTarBz2SenseVoice(archiveFile, tempDir)
                    archiveFile.delete()

                    if (!File(tempDir, "model.int8.onnx").exists() ||
                        !File(tempDir, "tokens.txt").exists()
                    ) {
                        throw IllegalStateException("解压后的 SenseVoice 模型文件不完整")
                    }
                }
                AsrEngine.VOSK -> {
                    val zipFile = File(tempDir, "model.zip")
                    downloadFile(spec.downloadUrl, zipFile) { pct ->
                        _state.update { it.copy(modelDownloadProgress = (pct * 0.85f).coerceIn(0f, 0.85f)) }
                    }

                    _state.update { it.copy(modelDownloadProgress = 0.9f) }
                    unzipStrippingTopFolder(zipFile, tempDir)
                    zipFile.delete()

                    if (!File(tempDir, "am/final.mdl").exists()) {
                        throw IllegalStateException("解压后的 Vosk 模型文件不完整")
                    }
                }
            }

            targetDir.deleteRecursively()
            if (!tempDir.renameTo(targetDir)) {
                tempDir.copyRecursively(targetDir, overwrite = true)
                tempDir.deleteRecursively()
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

    private fun downloadFile(url: String, destFile: File, onProgress: (Float) -> Unit) {
        val request = Request.Builder().url(url).build()
        MediaDownloadContainer.getOkHttpClient().newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("模型下载失败 (HTTP ${resp.code})")
            }
            val body = resp.body ?: throw IllegalStateException("模型响应为空")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L

            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            onProgress(downloadedBytes.toFloat() / totalBytes.toFloat())
                        }
                    }
                }
            }
        }
    }

    fun deleteModel(langCode: String) {
        File(modelsRootDir(), langCode).deleteRecursively()
        File(legacyVoskRootDir(), langCode).deleteRecursively()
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
            val spec = supportedModels.firstOrNull { it.langCode == langCode }
                ?: run {
                    _state.update { it.copy(errorMessage = "未知的识别模型") }
                    return@launch
                }
            try {
                if (!isModelInstalled(langCode)) {
                    _state.update {
                        it.copy(
                            isGenerating = true,
                            activeEpisodeId = episodeId,
                            progress = 0f,
                            statusText = "正在下载「${spec.displayName}」…",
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
                        statusText = "正在初始化本地模型并解码音频…",
                        errorMessage = null
                    )
                }

                onPrepareEpisodeCues()

                val generatedCount = when (spec.engine) {
                    AsrEngine.SHERPA_SENSE_VOICE -> {
                        runSherpaSenseVoicePipeline(
                            episodeId = episodeId,
                            mediaUrl = mediaUrl,
                            modelFolder = modelDir(langCode),
                            onCueGenerated = onCueGenerated
                        )
                    }
                    AsrEngine.VOSK -> {
                        runVoskPipeline(
                            episodeId = episodeId,
                            mediaUrl = mediaUrl,
                            modelFolder = modelDir(langCode),
                            onCueGenerated = onCueGenerated
                        )
                    }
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

    private suspend fun runSherpaSenseVoicePipeline(
        episodeId: Long,
        mediaUrl: String,
        modelFolder: File,
        onCueGenerated: suspend (SubtitleCueEntity) -> Unit
    ): Int {
        val senseVoiceModelPath = File(modelFolder, "model.int8.onnx").absolutePath
        val tokensPath = File(modelFolder, "tokens.txt").absolutePath

        val recognizerConfig = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = senseVoiceModelPath,
                    language = "auto",
                    useInverseTextNormalization = true
                ),
                tokens = tokensPath,
                numThreads = 2,
                provider = "cpu",
                debug = false
            ),
            decodingMethod = "greedy_search"
        )

        val recognizer = OfflineRecognizer(assetManager = null, config = recognizerConfig)
        val segmenter = AdaptiveSpeechSegmenter(TARGET_SAMPLE_RATE)
        var generatedCount = 0

        suspend fun transcribeSegment(startSample: Long, samples: FloatArray) {
            if (samples.size < TARGET_SAMPLE_RATE / 4) return
            val startMs = (startSample * 1000L) / TARGET_SAMPLE_RATE
            val durMs = (samples.size.toLong() * 1000L) / TARGET_SAMPLE_RATE
            val endMs = startMs + durMs.coerceAtLeast(600L)

            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, TARGET_SAMPLE_RATE)
                recognizer.decode(stream)
                val rawText = recognizer.getResult(stream).text
                val cleanText = cleanSenseVoiceText(rawText)
                if (cleanText.isNotEmpty()) {
                    generatedCount++
                    onCueGenerated(
                        SubtitleCueEntity(
                            episodeId = episodeId,
                            startMs = startMs,
                            endMs = endMs,
                            originalText = cleanText,
                            sourceType = SubtitleSource.ON_DEVICE_ASR
                        )
                    )
                }
            } finally {
                stream.release()
            }
        }

        try {
            decodeAudioStream(
                mediaUrl = mediaUrl,
                onProgress = { pct ->
                    _state.update {
                        it.copy(
                            progress = pct.coerceIn(0.02f, 0.99f),
                            statusText = "SenseVoice 正在高精度识别字幕 ${(pct * 100).toInt()}%"
                        )
                    }
                },
                onPcmChunk = { chunk, sampleRate, channelCount ->
                    val floats = convertPcmTo16kMonoFloats(chunk, sampleRate, channelCount)
                    val readySegments = segmenter.pushSamples(floats)
                    for ((startSample, segSamples) in readySegments) {
                        transcribeSegment(startSample, segSamples)
                    }
                }
            )

            val tailSegments = segmenter.flush()
            for ((startSample, segSamples) in tailSegments) {
                transcribeSegment(startSample, segSamples)
            }
            return generatedCount
        } finally {
            runCatching { recognizer.release() }
        }
    }

    /**
     * Energy-adaptive pause segmenter operating on 20 ms frames (320 samples @ 16 kHz).
     * Splits utterances at natural speech pauses or minimum-energy valleys between 1.8 s and 10 s,
     * preserving 160 ms lead/tail context so SenseVoice never clips initial/final syllables.
     */
    private class AdaptiveSpeechSegmenter(private val sampleRate: Int) {
        private val frameSize = (sampleRate * 20) / 1000 // 320 samples = 20ms
        private val minSpeechFrames = 15                 // 300ms minimum utterance
        private val preferredSplitFrames = 90            // 1.8s before honoring short pauses
        private val minSilenceBreakFrames = 18           // 360ms pause triggers natural split
        private val maxSegmentFrames = 500               // 10s cap before cutting at lowest-energy valley

        private val pendingFrame = FloatArray(frameSize)
        private var pendingCount = 0
        private var totalSamplesProcessed = 0L

        private var noiseFloorRms = 0.008f
        private val activeFrames = mutableListOf<FloatArray>()
        private val activeFrameRms = mutableListOf<Float>()
        private var activeStartSample = 0L
        private var silentRunFrames = 0
        private val preRollFrames = ArrayDeque<FloatArray>(8)

        fun pushSamples(samples: FloatArray): List<Pair<Long, FloatArray>> {
            val out = mutableListOf<Pair<Long, FloatArray>>()
            var offset = 0
            while (offset < samples.size) {
                val take = minOf(frameSize - pendingCount, samples.size - offset)
                System.arraycopy(samples, offset, pendingFrame, pendingCount, take)
                pendingCount += take
                offset += take
                if (pendingCount == frameSize) {
                    val frame = pendingFrame.copyOf()
                    pendingCount = 0
                    processFrame(frame, totalSamplesProcessed)?.let { out += it }
                    totalSamplesProcessed += frameSize
                }
            }
            return out
        }

        fun flush(): List<Pair<Long, FloatArray>> {
            val out = mutableListOf<Pair<Long, FloatArray>>()
            if (pendingCount > 0) {
                val frame = FloatArray(frameSize)
                System.arraycopy(pendingFrame, 0, frame, 0, pendingCount)
                pendingCount = 0
                processFrame(frame, totalSamplesProcessed)?.let { out += it }
                totalSamplesProcessed += frameSize
            }
            if (activeFrames.size >= minSpeechFrames) {
                out += emitActiveSegment(activeFrames.size)
            } else {
                activeFrames.clear()
                activeFrameRms.clear()
            }
            return out
        }

        private fun processFrame(frame: FloatArray, frameStartSample: Long): Pair<Long, FloatArray>? {
            var sumSq = 0.0
            for (v in frame) sumSq += (v * v).toDouble()
            val rms = kotlin.math.sqrt(sumSq / frame.size).toFloat()

            val speechThreshold = maxOf(0.012f, noiseFloorRms * 2.6f)
            val isSpeech = rms >= speechThreshold
            if (!isSpeech) {
                noiseFloorRms = (noiseFloorRms * 0.94f + rms * 0.06f).coerceIn(0.002f, 0.025f)
            }

            if (activeFrames.isEmpty()) {
                if (isSpeech) {
                    val preCount = preRollFrames.size
                    activeStartSample = (frameStartSample - preCount.toLong() * frameSize).coerceAtLeast(0L)
                    while (preRollFrames.isNotEmpty()) {
                        val pre = preRollFrames.removeFirst()
                        activeFrames += pre
                        activeFrameRms += 0.01f
                    }
                    activeFrames += frame
                    activeFrameRms += rms
                    silentRunFrames = 0
                } else {
                    if (preRollFrames.size >= 6) preRollFrames.removeFirst()
                    preRollFrames.addLast(frame)
                }
                return null
            }

            activeFrames += frame
            activeFrameRms += rms
            silentRunFrames = if (isSpeech) 0 else silentRunFrames + 1

            val count = activeFrames.size
            if (count >= preferredSplitFrames && silentRunFrames >= minSilenceBreakFrames) {
                val keepCount = (count - minSilenceBreakFrames / 2).coerceAtLeast(minSpeechFrames)
                return emitActiveSegment(keepCount)
            }

            if (count >= maxSegmentFrames) {
                var minIdx = count - 1
                var minEnergy = Float.MAX_VALUE
                val searchStart = (count * 2) / 3
                for (i in searchStart until count) {
                    if (activeFrameRms[i] < minEnergy) {
                        minEnergy = activeFrameRms[i]
                        minIdx = i
                    }
                }
                return emitActiveSegment((minIdx + 1).coerceAtLeast(minSpeechFrames))
            }
            return null
        }

        private fun emitActiveSegment(takeFrames: Int): Pair<Long, FloatArray> {
            val clamped = takeFrames.coerceIn(1, activeFrames.size)
            val merged = FloatArray(clamped * frameSize)
            for (i in 0 until clamped) {
                System.arraycopy(activeFrames[i], 0, merged, i * frameSize, frameSize)
            }
            val segStart = activeStartSample

            val remaining = activeFrames.size - clamped
            if (remaining > 0) {
                val leftoverFrames = activeFrames.subList(clamped, activeFrames.size).toList()
                val leftoverRms = activeFrameRms.subList(clamped, activeFrameRms.size).toList()
                activeFrames.clear()
                activeFrameRms.clear()
                activeFrames.addAll(leftoverFrames)
                activeFrameRms.addAll(leftoverRms)
                activeStartSample = segStart + clamped.toLong() * frameSize
            } else {
                activeFrames.clear()
                activeFrameRms.clear()
            }
            silentRunFrames = 0
            return segStart to merged
        }
    }

    private suspend fun runVoskPipeline(
        episodeId: Long,
        mediaUrl: String,
        modelFolder: File,
        onCueGenerated: suspend (SubtitleCueEntity) -> Unit
    ): Int {
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        val model = Model(modelFolder.absolutePath)
        var recognizer: Recognizer? = null
        var generatedCount = 0
        val pcmAccumulator = ByteArrayOutputStream(8192)

        try {
            recognizer = Recognizer(model, TARGET_SAMPLE_RATE.toFloat()).apply {
                setWords(true)
            }

            decodeAudioStream(
                mediaUrl = mediaUrl,
                onProgress = { pct ->
                    _state.update {
                        it.copy(
                            progress = pct.coerceIn(0.02f, 0.99f),
                            statusText = "Vosk 轻量引擎正在识别字幕 ${(pct * 100).toInt()}%"
                        )
                    }
                },
                onPcmChunk = { chunk, sampleRate, channelCount ->
                    val mono16k = convertPcmTo16kMonoBytes(chunk, sampleRate, channelCount)
                    if (mono16k.isNotEmpty()) {
                        pcmAccumulator.write(mono16k)
                        if (pcmAccumulator.size() >= 4096) {
                            val bytes = pcmAccumulator.toByteArray()
                            pcmAccumulator.reset()
                            if (recognizer.acceptWaveForm(bytes, bytes.size)) {
                                val cues = parseVoskResultToCues(recognizer.result, episodeId)
                                for (cue in cues) {
                                    generatedCount++
                                    onCueGenerated(cue)
                                }
                            }
                        }
                    }
                }
            )

            if (pcmAccumulator.size() > 0) {
                val tail = pcmAccumulator.toByteArray()
                if (recognizer.acceptWaveForm(tail, tail.size)) {
                    val cues = parseVoskResultToCues(recognizer.result, episodeId)
                    for (cue in cues) {
                        generatedCount++
                        onCueGenerated(cue)
                    }
                }
            }

            val tailCues = parseVoskResultToCues(recognizer.finalResult, episodeId)
            for (cue in tailCues) {
                generatedCount++
                onCueGenerated(cue)
            }
            return generatedCount
        } finally {
            runCatching { recognizer?.close() }
            runCatching { model.close() }
        }
    }

    private suspend fun decodeAudioStream(
        mediaUrl: String,
        onProgress: (Float) -> Unit,
        onPcmChunk: suspend (pcmBytes: ByteArray, sampleRate: Int, channelCount: Int) -> Unit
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

                            onPcmChunk(chunk, sampleRate, channelCount)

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
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { mediaDataSource.close() }
        }
    }

    private fun convertPcmTo16kMonoFloats(
        pcm16Bytes: ByteArray,
        sourceSampleRate: Int,
        channelCount: Int
    ): FloatArray {
        if (pcm16Bytes.size < 2 || channelCount <= 0 || sourceSampleRate <= 0) return FloatArray(0)
        val totalSamples = pcm16Bytes.size / 2
        val frameCount = totalSamples / channelCount
        if (frameCount == 0) return FloatArray(0)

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
        val outFloats = FloatArray(outCount)
        for (i in 0 until outCount) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, frameCount - 1)
            val idx1 = (idx0 + 1).coerceIn(0, frameCount - 1)
            val frac = (srcPos - idx0).toFloat()
            val interpolated = monoSamples[idx0] + (monoSamples[idx1] - monoSamples[idx0]) * frac
            outFloats[i] = (interpolated / 32768f).coerceIn(-1f, 1f)
        }
        return outFloats
    }

    private fun convertPcmTo16kMonoBytes(
        pcm16Bytes: ByteArray,
        sourceSampleRate: Int,
        channelCount: Int
    ): ByteArray {
        val floats = convertPcmTo16kMonoFloats(pcm16Bytes, sourceSampleRate, channelCount)
        if (floats.isEmpty()) return ByteArray(0)
        val outBytes = ByteArray(floats.size * 2)
        for (i in floats.indices) {
            val sample = (floats[i] * 32767f).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            outBytes[i * 2] = (sample.toInt() and 0xFF).toByte()
            outBytes[i * 2 + 1] = ((sample.toInt() shr 8) and 0xFF).toByte()
        }
        return outBytes
    }

    private fun cleanSenseVoiceText(raw: String): String {
        return raw.replace(SENSEVOICE_TAG_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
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

    private fun extractTarBz2SenseVoice(archiveFile: File, destDir: File) {
        BufferedInputStream(archiveFile.inputStream()).use { bis ->
            BZip2CompressorInputStream(bis).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    var entry = tarIn.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val fileName = entry.name.substringAfterLast('/')
                            if (fileName == "model.int8.onnx" || fileName == "tokens.txt") {
                                val outFile = File(destDir, fileName)
                                if (!outFile.canonicalPath.startsWith(destDir.canonicalPath)) {
                                    throw SecurityException("非法压缩包路径")
                                }
                                FileOutputStream(outFile).use { fos ->
                                    tarIn.copyTo(fos)
                                }
                            }
                        }
                        entry = tarIn.nextEntry
                    }
                }
            }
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
        private const val VAD_WINDOW_SIZE = 512
        private val SENSEVOICE_TAG_REGEX = Regex("<\\|[^|]+\\|>")
    }
}
