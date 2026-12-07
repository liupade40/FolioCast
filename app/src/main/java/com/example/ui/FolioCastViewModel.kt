package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.FolioCastApp
import com.example.data.local.ArticleWithFeed
import com.example.data.local.CategoryEntity
import com.example.data.local.CategoryWithCount
import com.example.data.local.DownloadState
import com.example.data.local.EpisodeWithFeed
import com.example.data.local.FeedWithCounts
import com.example.data.local.SubtitleCueEntity
import com.example.data.local.SubtitleSource
import com.example.data.network.StarterFeeds
import com.example.data.prefs.ThemeMode
import com.example.data.prefs.UserSettings
import com.example.data.repository.SupportedLanguage
import com.example.data.repository.SyncFeedResult
import com.example.media.AsrModelSpec
import com.example.media.LocalAudioSubtitleGenerator
import com.example.media.MediaDownloadContainer
import com.example.media.PlaybackUiState
import com.example.media.SubtitleGenerationState
import com.example.worker.FeedSyncWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ArticleFilterState(
    val categoryId: Long? = null,
    val feedId: Long? = null,
    val onlyUnread: Boolean = false,
    val onlyStarred: Boolean = false,
    val query: String = ""
)

data class PodcastFilterState(
    val categoryId: Long? = null,
    val onlyDownloaded: Boolean = false,
    val onlyStarred: Boolean = false,
    val query: String = ""
)

data class OperationStatus(
    val isSyncing: Boolean = false,
    val isAddingFeed: Boolean = false,
    val isTranslatingArticle: Boolean = false,
    val isTranslatingSubtitles: Boolean = false,
    val subtitleTranslationProgress: Pair<Int, Int>? = null,
    val isLoadingTranscript: Boolean = false,
    val downloadingLangCode: String? = null,
    val downloadedLangCodes: Set<String> = emptySet(),
    val cacheBytes: Long = 0L
)

@OptIn(ExperimentalCoroutinesApi::class)
class FolioCastViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FolioCastApp
    private val db = app.database
    private val prefs = app.userPreferences
    private val syncRepo = app.feedSyncRepository
    private val subtitleRepo = app.subtitleTranslationRepository
    val playbackController = app.playbackController

    private val _articleFilter = MutableStateFlow(ArticleFilterState())
    val articleFilter: StateFlow<ArticleFilterState> = _articleFilter.asStateFlow()

    private val _podcastFilter = MutableStateFlow(PodcastFilterState())
    val podcastFilter: StateFlow<PodcastFilterState> = _podcastFilter.asStateFlow()

    private val _status = MutableStateFlow(OperationStatus())
    val status: StateFlow<OperationStatus> = _status.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    val settings: StateFlow<UserSettings> = prefs.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        UserSettings()
    )

    val categories: StateFlow<List<CategoryWithCount>> = syncRepo.categoriesWithCounts.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val feeds: StateFlow<List<FeedWithCounts>> = syncRepo.feedsWithCounts.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    val articles: StateFlow<List<ArticleWithFeed>> = _articleFilter.flatMapLatest { f ->
        db.articleDao().observeFilteredArticles(
            categoryId = f.categoryId,
            feedId = f.feedId,
            onlyUnread = f.onlyUnread,
            onlyStarred = f.onlyStarred,
            query = f.query.trim()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val episodes: StateFlow<List<EpisodeWithFeed>> = _podcastFilter.flatMapLatest { f ->
        db.episodeDao().observeFilteredEpisodes(
            categoryId = f.categoryId,
            onlyDownloaded = f.onlyDownloaded,
            onlyStarred = f.onlyStarred,
            query = f.query.trim()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadQueue: StateFlow<List<EpisodeWithFeed>> = db.episodeDao()
        .observeDownloadQueueEpisodes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playbackState: StateFlow<PlaybackUiState> = playbackController.state

    val supportedLanguages: List<SupportedLanguage> = subtitleRepo.supportedLanguages

    private val subtitleGenerator = LocalAudioSubtitleGenerator(app)
    val asrModels: List<AsrModelSpec> = subtitleGenerator.supportedModels
    val subtitleGenState: StateFlow<SubtitleGenerationState> = subtitleGenerator.state

    init {
        playbackController.connect()
        refreshStorageAndModels()
        // Record embedded media cues into Room whenever ExoPlayer emits closed captions
        viewModelScope.launch {
            playbackController.state.collect { pState ->
                val epId = pState.currentEpisodeId
                val cue = pState.embeddedCueText
                if (epId != null && !cue.isNullOrBlank()) {
                    subtitleRepo.recordEmbeddedTrackCue(epId, pState.positionMs, cue)
                }
            }
        }
    }

    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun refreshStorageAndModels() {
        viewModelScope.launch {
            val models = subtitleRepo.getDownloadedLanguageCodes()
            val bytes = MediaDownloadContainer.getDownloadedCacheBytes(app)
            _status.update { it.copy(downloadedLangCodes = models, cacheBytes = bytes) }
        }
    }

    fun updateArticleCategoryFilter(categoryId: Long?) {
        _articleFilter.update { it.copy(categoryId = categoryId, feedId = null) }
    }

    fun updateArticleFeedFilter(feedId: Long?) {
        _articleFilter.update { it.copy(feedId = feedId, categoryId = null) }
    }

    fun toggleOnlyUnread() {
        _articleFilter.update { it.copy(onlyUnread = !it.onlyUnread) }
    }

    fun toggleOnlyStarredArticles() {
        _articleFilter.update { it.copy(onlyStarred = !it.onlyStarred) }
    }

    fun updateArticleSearch(query: String) {
        _articleFilter.update { it.copy(query = query) }
    }

    fun updatePodcastCategoryFilter(categoryId: Long?) {
        _podcastFilter.update { it.copy(categoryId = categoryId) }
    }

    fun toggleOnlyDownloadedPodcasts() {
        _podcastFilter.update { it.copy(onlyDownloaded = !it.onlyDownloaded) }
    }

    fun toggleOnlyStarredPodcasts() {
        _podcastFilter.update { it.copy(onlyStarred = !it.onlyStarred) }
    }

    fun updatePodcastSearch(query: String) {
        _podcastFilter.update { it.copy(query = query) }
    }

    fun observeArticle(articleId: Long): Flow<ArticleWithFeed?> =
        db.articleDao().observeArticleById(articleId)

    fun observeEpisode(episodeId: Long): Flow<EpisodeWithFeed?> =
        db.episodeDao().observeEpisodeById(episodeId)

    fun observeSubtitleCues(episodeId: Long): Flow<List<SubtitleCueEntity>> =
        subtitleRepo.observeCues(episodeId)

    fun syncAllFeeds() {
        if (_status.value.isSyncing) return
        viewModelScope.launch {
            _status.update { it.copy(isSyncing = true) }
            val (ok, fail) = syncRepo.syncAllFeeds()
            _status.update { it.copy(isSyncing = false) }
            refreshStorageAndModels()
            val msg = when {
                ok == 0 && fail == 0 -> "暂无启用的订阅源，请先添加"
                fail == 0 -> "已静默同步 $ok 个订阅源"
                else -> "同步完成：成功 $ok 个，失败 $fail 个"
            }
            _messages.tryEmit(msg)
        }
    }

    fun addCustomFeed(
        url: String,
        categoryId: Long?,
        autoDownload: Boolean,
        maxKeep: Int,
        onComplete: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            _status.update { it.copy(isAddingFeed = true) }
            when (val res = syncRepo.addAndSyncFeed(url, categoryId, autoDownload, maxKeep)) {
                is SyncFeedResult.Success -> {
                    _messages.tryEmit("已订阅「${res.title}」，抓取 ${res.addedItems} 条内容")
                    onComplete(true)
                }
                is SyncFeedResult.NotModified -> {
                    _messages.tryEmit("订阅源已存在且已是最新内容")
                    onComplete(true)
                }
                is SyncFeedResult.Failure -> {
                    _messages.tryEmit(res.message)
                    onComplete(false)
                }
            }
            _status.update { it.copy(isAddingFeed = false) }
            refreshStorageAndModels()
        }
    }

    fun importStarterFeeds() {
        if (_status.value.isSyncing) return
        viewModelScope.launch {
            _status.update { it.copy(isSyncing = true) }
            val count = syncRepo.importStarterPresets(StarterFeeds.presets)
            _status.update { it.copy(isSyncing = false) }
            refreshStorageAndModels()
            _messages.tryEmit(
                if (count > 0) "已导入 $count 个精选示例订阅源并离线缓存" else "示例订阅源导入受限，请检查网络后重试"
            )
        }
    }

    fun importOpmlContent(opmlXml: String) {
        viewModelScope.launch {
            _status.update { it.copy(isSyncing = true) }
            val count = syncRepo.importOpml(opmlXml)
            _status.update { it.copy(isSyncing = false) }
            _messages.tryEmit(if (count > 0) "OPML 成功导入 $count 个订阅源" else "未解析到有效的 OPML 订阅源")
        }
    }

    suspend fun exportOpmlContent(): String = syncRepo.exportOpml()

    fun addCategory(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val nextOrder = categories.value.size
            db.categoryDao().insert(CategoryEntity(name = clean, sortOrder = nextOrder))
            _messages.tryEmit("已创建分类「$clean」")
        }
    }

    fun renameCategory(category: CategoryEntity, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            db.categoryDao().update(category.copy(name = clean))
        }
    }

    fun deleteCategory(categoryId: Long) {
        viewModelScope.launch {
            db.categoryDao().deleteById(categoryId)
            if (_articleFilter.value.categoryId == categoryId) updateArticleCategoryFilter(null)
            if (_podcastFilter.value.categoryId == categoryId) updatePodcastCategoryFilter(null)
        }
    }

    fun updateFeedCategory(feedId: Long, categoryId: Long?) {
        viewModelScope.launch {
            db.feedDao().updateCategory(feedId, categoryId)
        }
    }

    fun updateFeedAutoDownload(feedId: Long, enabled: Boolean, maxKeep: Int) {
        viewModelScope.launch {
            db.feedDao().updatePodcastDownloadConfig(feedId, enabled, maxKeep.coerceIn(1, 10))
            if (enabled) {
                db.feedDao().getById(feedId)?.let { syncRepo.applyPodcastAutoDownload(it) }
            }
        }
    }

    fun setFeedEnabled(feedId: Long, enabled: Boolean) {
        viewModelScope.launch {
            db.feedDao().setEnabled(feedId, enabled)
        }
    }

    fun syncSingleFeed(feedId: Long) {
        viewModelScope.launch {
            val feed = db.feedDao().getById(feedId) ?: return@launch
            when (val res = syncRepo.syncSingleFeed(feed)) {
                is SyncFeedResult.Success -> _messages.tryEmit("「${res.title}」已更新")
                is SyncFeedResult.NotModified -> _messages.tryEmit("「${feed.title}」暂无新内容")
                is SyncFeedResult.Failure -> _messages.tryEmit(res.message)
            }
            refreshStorageAndModels()
        }
    }

    fun deleteFeed(feedId: Long) {
        viewModelScope.launch {
            val cachedEpisodes = db.episodeDao().getCachedOrQueuedForFeed(feedId)
            cachedEpisodes.forEach { ep ->
                MediaDownloadContainer.removeDownload(app, ep.id, ep.mediaUrl)
            }
            db.feedDao().deleteById(feedId)
            refreshStorageAndModels()
            _messages.tryEmit("已删除订阅源及相关本地缓存")
        }
    }

    fun markArticleRead(articleId: Long, read: Boolean) {
        viewModelScope.launch {
            db.articleDao().setRead(articleId, read)
        }
    }

    fun toggleArticleStarred(articleId: Long, currentStarred: Boolean) {
        viewModelScope.launch {
            db.articleDao().setStarred(articleId, !currentStarred)
        }
    }

    fun markAllArticlesRead() {
        viewModelScope.launch {
            db.articleDao().markAllRead(_articleFilter.value.categoryId)
            _messages.tryEmit("已将当前分类文章全部标为已读")
        }
    }

    fun translateArticle(article: ArticleWithFeed) {
        if (_status.value.isTranslatingArticle) return
        viewModelScope.launch {
            _status.update { it.copy(isTranslatingArticle = true) }
            val currentSettings = settings.value
            val result = subtitleRepo.translateArticle(
                articleId = article.article.id,
                title = article.article.title,
                plainText = article.article.plainText,
                targetLangCode = currentSettings.targetTranslationLangCode,
                wifiOnly = false
            )
            _status.update { it.copy(isTranslatingArticle = false) }
            refreshStorageAndModels()
            result.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "端侧翻译失败，请检查网络以下载语言包")
            }
        }
    }

    fun playEpisode(episodeWithFeed: EpisodeWithFeed) {
        playbackController.playEpisode(episodeWithFeed)
        val ep = episodeWithFeed.episode
        if (!ep.transcriptUrl.isNullOrBlank() && !ep.localTranscriptLoaded) {
            loadRssTranscript(ep.id, autoTranslate = settings.value.autoTranslateSubtitles)
        }
    }

    fun toggleEpisodeDownload(episodeWithFeed: EpisodeWithFeed) {
        val ep = episodeWithFeed.episode
        when (ep.downloadState) {
            DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.COMPLETED -> {
                MediaDownloadContainer.removeDownload(app, ep.id, ep.mediaUrl)
                _messages.tryEmit("已移除本地缓存")
            }
            else -> {
                MediaDownloadContainer.enqueueDownload(app, ep.id, ep.mediaUrl, ep.title)
                _messages.tryEmit("已加入离线缓存队列")
            }
        }
        viewModelScope.launch { refreshStorageAndModels() }
    }

    fun toggleEpisodePlayed(episodeId: Long, currentPlayed: Boolean) {
        viewModelScope.launch {
            db.episodeDao().setPlayed(episodeId, !currentPlayed)
        }
    }

    fun toggleEpisodeStarred(episodeId: Long, currentStarred: Boolean) {
        viewModelScope.launch {
            db.episodeDao().setStarred(episodeId, !currentStarred)
        }
    }

    fun loadRssTranscript(episodeId: Long, autoTranslate: Boolean = false) {
        viewModelScope.launch {
            _status.update { it.copy(isLoadingTranscript = true) }
            val res = subtitleRepo.loadRssTranscriptIfAvailable(episodeId)
            _status.update { it.copy(isLoadingTranscript = false) }
            res.onSuccess { count ->
                if (count > 0) {
                    _messages.tryEmit("已加载 $count 条 RSS 字幕")
                    if (autoTranslate) translateEpisodeSubtitles(episodeId)
                } else {
                    _messages.tryEmit("该播客单集未附带外挂字幕文件")
                }
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "字幕加载失败")
            }
        }
    }

    fun translateEpisodeSubtitles(episodeId: Long) {
        if (_status.value.isTranslatingSubtitles) return
        viewModelScope.launch {
            _status.update {
                it.copy(
                    isTranslatingSubtitles = true,
                    subtitleTranslationProgress = 0 to 0
                )
            }
            val result = subtitleRepo.translateEpisodeCues(
                episodeId = episodeId,
                targetLangCode = settings.value.targetTranslationLangCode,
                wifiOnly = false
            ) { done, total ->
                _status.update { it.copy(subtitleTranslationProgress = done to total) }
            }
            _status.update {
                it.copy(
                    isTranslatingSubtitles = false,
                    subtitleTranslationProgress = null
                )
            }
            refreshStorageAndModels()
            result.onSuccess { count ->
                if (count > 0) _messages.tryEmit("已完成 $count 条字幕的本地离线翻译")
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "端侧字幕翻译失败")
            }
        }
    }

    fun generateLocalSubtitlesFromAudio(episode: EpisodeWithFeed, langCode: String) {
        val ep = episode.episode
        subtitleGenerator.startGeneratingSubtitles(
            episodeId = ep.id,
            mediaUrl = ep.mediaUrl,
            langCode = langCode,
            onPrepareEpisodeCues = {
                db.subtitleCueDao().deleteByEpisodeAndSource(ep.id, SubtitleSource.ON_DEVICE_ASR)
            },
            onCueGenerated = { cue ->
                db.subtitleCueDao().insert(cue)
            },
            onCompleted = { count ->
                if (count > 0) {
                    db.episodeDao().setTranscriptLoaded(ep.id, true)
                    _messages.tryEmit("已从音频离线生成 $count 条时间轴字幕")
                    if (settings.value.autoTranslateSubtitles) {
                        translateEpisodeSubtitles(ep.id)
                    }
                } else {
                    _messages.tryEmit("未在该音频中识别到清晰语音，可切换识别语种重试")
                }
            }
        )
    }

    fun cancelSubtitleGeneration() {
        subtitleGenerator.cancelGeneration()
        _messages.tryEmit("已取消字幕生成")
    }

    fun downloadAsrModel(langCode: String) {
        viewModelScope.launch {
            val res = subtitleGenerator.downloadModel(langCode)
            res.onSuccess { _messages.tryEmit("离线语音识别模型已就绪") }
                .onFailure { err -> _messages.tryEmit(err.localizedMessage ?: "模型下载失败") }
        }
    }

    fun deleteAsrModel(langCode: String) {
        subtitleGenerator.deleteModel(langCode)
        _messages.tryEmit("已删除离线语音识别模型")
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun setReaderFontSize(sizeSp: Float) {
        viewModelScope.launch { prefs.setReaderFontSize(sizeSp) }
    }

    fun setReaderLineHeight(multiplier: Float) {
        viewModelScope.launch { prefs.setReaderLineHeight(multiplier) }
    }

    fun setSyncIntervalHours(hours: Int) {
        viewModelScope.launch {
            prefs.setSyncIntervalHours(hours)
            FeedSyncWorker.schedulePeriodicSync(app, hours, settings.value.wifiOnlyAutoDownload)
        }
    }

    fun setWifiOnlyAutoDownload(wifiOnly: Boolean) {
        viewModelScope.launch {
            prefs.setWifiOnlyAutoDownload(wifiOnly)
            MediaDownloadContainer.updateNetworkRequirements(app, wifiOnly)
            FeedSyncWorker.schedulePeriodicSync(app, settings.value.syncIntervalHours, wifiOnly)
        }
    }

    fun setGlobalMaxEpisodesPerFeed(count: Int) {
        viewModelScope.launch { prefs.setGlobalMaxEpisodesPerFeed(count) }
    }

    fun setTargetTranslationLangCode(langCode: String) {
        viewModelScope.launch { prefs.setTargetTranslationLangCode(langCode) }
    }

    fun setAutoTranslateSubtitles(enabled: Boolean) {
        viewModelScope.launch { prefs.setAutoTranslateSubtitles(enabled) }
    }

    fun downloadLanguageModel(langCode: String) {
        viewModelScope.launch {
            _status.update { it.copy(downloadingLangCode = langCode) }
            val res = subtitleRepo.downloadLanguageModel(langCode, wifiOnly = false)
            _status.update { it.copy(downloadingLangCode = null) }
            refreshStorageAndModels()
            res.onSuccess {
                _messages.tryEmit("离线翻译模型已下载就绪")
            }.onFailure { err ->
                _messages.tryEmit(err.localizedMessage ?: "语言模型下载失败")
            }
        }
    }

    fun deleteLanguageModel(langCode: String) {
        viewModelScope.launch {
            subtitleRepo.deleteLanguageModel(langCode)
            refreshStorageAndModels()
            _messages.tryEmit("已移除本地翻译模型")
        }
    }

    fun clearAllMediaCache() {
        viewModelScope.launch {
            MediaDownloadContainer.clearAllDownloads(app)
            val allFeeds = feeds.value
            for (feedItem in allFeeds) {
                val cached = db.episodeDao().getCachedOrQueuedForFeed(feedItem.feed.id)
                for (ep in cached) {
                    db.episodeDao().updateDownloadState(ep.id, DownloadState.NONE, 0f)
                }
            }
            refreshStorageAndModels()
            _messages.tryEmit("已清空播客离线音频缓存")
        }
    }

    override fun onCleared() {
        subtitleGenerator.cancelGeneration()
        super.onCleared()
    }
}
