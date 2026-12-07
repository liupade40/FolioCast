package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.local.ArticleEntity
import com.example.data.local.CategoryEntity
import com.example.data.local.DownloadState
import com.example.data.local.EpisodeEntity
import com.example.data.local.FeedEntity
import com.example.data.local.FolioCastDatabase
import com.example.data.network.OpmlOutline
import com.example.data.network.RssXmlParser
import com.example.data.network.StarterFeedPreset
import com.example.data.prefs.UserPreferences
import com.example.media.MediaDownloadContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Request

sealed class SyncFeedResult {
    data class Success(val feedId: Long, val title: String, val addedItems: Int) : SyncFeedResult()
    data class NotModified(val feedId: Long) : SyncFeedResult()
    data class Failure(val message: String) : SyncFeedResult()
}

class FeedSyncRepository(
    private val context: Context,
    private val database: FolioCastDatabase,
    private val preferences: UserPreferences
) {
    private val categoryDao = database.categoryDao()
    private val feedDao = database.feedDao()
    private val articleDao = database.articleDao()
    private val episodeDao = database.episodeDao()
    private val httpClient = MediaDownloadContainer.getOkHttpClient()

    val categoriesWithCounts = categoryDao.observeCategoriesWithCounts()
    val feedsWithCounts = feedDao.observeFeedsWithCounts()

    suspend fun addAndSyncFeed(
        rawUrl: String,
        categoryId: Long?,
        autoDownload: Boolean = true,
        maxKeepDownloads: Int = 3
    ): SyncFeedResult = withContext(Dispatchers.IO) {
        val url = normalizeFeedUrl(rawUrl)
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return@withContext SyncFeedResult.Failure("请输入有效的 http:// 或 https:// 订阅地址")
        }
        val existing = feedDao.getByUrl(url)
        if (existing != null) {
            return@withContext syncSingleFeed(existing)
        }

        val fetchResult = fetchXmlBody(url, etag = null, lastModified = null)
        when (fetchResult) {
            is FetchXmlOutcome.Error -> SyncFeedResult.Failure(fetchResult.message)
            is FetchXmlOutcome.NotModified -> SyncFeedResult.Failure("未获取到有效订阅内容")
            is FetchXmlOutcome.Success -> {
                val parsed = runCatching { RssXmlParser.parseFeed(fetchResult.body, url) }
                    .getOrElse { return@withContext SyncFeedResult.Failure("XML 解析失败：${it.localizedMessage ?: "格式不支持"}") }

                if (parsed.articles.isEmpty() && parsed.episodes.isEmpty()) {
                    return@withContext SyncFeedResult.Failure("未在该地址解析到文章或播客单集")
                }

                val feedEntity = FeedEntity(
                    url = url,
                    title = parsed.title,
                    description = parsed.description,
                    siteUrl = parsed.siteUrl,
                    imageUrl = parsed.imageUrl,
                    feedType = parsed.feedType,
                    categoryId = categoryId,
                    etag = fetchResult.etag,
                    lastModified = fetchResult.lastModified,
                    autoDownloadEnabled = autoDownload,
                    maxKeepDownloads = maxKeepDownloads,
                    isEnabled = true,
                    lastSyncedAt = System.currentTimeMillis(),
                    lastError = null
                )
                val feedId = feedDao.insert(feedEntity)
                val persistedFeed = feedEntity.copy(id = feedId)
                saveParsedContent(persistedFeed, parsed)
                val addedCount = parsed.articles.size + parsed.episodes.size
                applyPodcastAutoDownload(persistedFeed)
                SyncFeedResult.Success(feedId, parsed.title, addedCount)
            }
        }
    }

    suspend fun syncAllFeeds(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val feeds = feedDao.getEnabledFeedsOnce()
        var syncedCount = 0
        var errorCount = 0
        for (feed in feeds) {
            when (syncSingleFeed(feed)) {
                is SyncFeedResult.Success, is SyncFeedResult.NotModified -> syncedCount++
                is SyncFeedResult.Failure -> errorCount++
            }
        }
        preferences.setLastSyncTime(System.currentTimeMillis())
        syncedCount to errorCount
    }

    suspend fun syncSingleFeed(feed: FeedEntity): SyncFeedResult = withContext(Dispatchers.IO) {
        when (val outcome = fetchXmlBody(feed.url, feed.etag, feed.lastModified)) {
            is FetchXmlOutcome.NotModified -> {
                feedDao.updateSyncMetadata(
                    feedId = feed.id,
                    timestamp = System.currentTimeMillis(),
                    error = null,
                    etag = feed.etag,
                    lastModified = feed.lastModified
                )
                applyPodcastAutoDownload(feed)
                SyncFeedResult.NotModified(feed.id)
            }
            is FetchXmlOutcome.Error -> {
                feedDao.updateSyncMetadata(
                    feedId = feed.id,
                    timestamp = System.currentTimeMillis(),
                    error = outcome.message,
                    etag = feed.etag,
                    lastModified = feed.lastModified
                )
                SyncFeedResult.Failure(outcome.message)
            }
            is FetchXmlOutcome.Success -> {
                val parsed = runCatching { RssXmlParser.parseFeed(outcome.body, feed.url) }
                    .getOrElse {
                        val msg = "XML 解析失败"
                        feedDao.updateSyncMetadata(feed.id, System.currentTimeMillis(), msg, feed.etag, feed.lastModified)
                        return@withContext SyncFeedResult.Failure(msg)
                    }

                val updatedFeed = feed.copy(
                    title = parsed.title.ifBlank { feed.title },
                    description = parsed.description.ifBlank { feed.description },
                    siteUrl = parsed.siteUrl.ifBlank { feed.siteUrl },
                    imageUrl = parsed.imageUrl ?: feed.imageUrl,
                    feedType = parsed.feedType,
                    etag = outcome.etag,
                    lastModified = outcome.lastModified,
                    lastSyncedAt = System.currentTimeMillis(),
                    lastError = null
                )
                feedDao.update(updatedFeed)
                saveParsedContent(updatedFeed, parsed)
                applyPodcastAutoDownload(updatedFeed)
                SyncFeedResult.Success(feed.id, updatedFeed.title, parsed.articles.size + parsed.episodes.size)
            }
        }
    }

    suspend fun importStarterPresets(presets: List<StarterFeedPreset>): Int = withContext(Dispatchers.IO) {
        val categories = categoryDao.getAllOnce().toMutableList()
        var added = 0
        for (preset in presets) {
            var cat = categories.firstOrNull { it.name == preset.categoryName }
            if (cat == null) {
                val id = categoryDao.insert(CategoryEntity(name = preset.categoryName, sortOrder = categories.size))
                cat = CategoryEntity(id = id, name = preset.categoryName, sortOrder = categories.size)
                categories += cat
            }
            if (feedDao.getByUrl(preset.url) == null) {
                val res = addAndSyncFeed(preset.url, cat.id, autoDownload = true, maxKeepDownloads = 2)
                if (res is SyncFeedResult.Success) added++
            }
        }
        preferences.setLastSyncTime(System.currentTimeMillis())
        added
    }

    suspend fun importOpml(opmlContent: String): Int = withContext(Dispatchers.IO) {
        val outlines: List<OpmlOutline> = RssXmlParser.parseOpml(opmlContent)
        if (outlines.isEmpty()) return@withContext 0
        val categories = categoryDao.getAllOnce().toMutableList()
        var imported = 0
        for (outline in outlines) {
            val catId = outline.categoryName?.let { name ->
                val existing = categories.firstOrNull { it.name.equals(name, ignoreCase = true) }
                if (existing != null) existing.id else {
                    val newId = categoryDao.insert(CategoryEntity(name = name, sortOrder = categories.size))
                    categories += CategoryEntity(id = newId, name = name, sortOrder = categories.size)
                    newId
                }
            }
            val result = addAndSyncFeed(outline.xmlUrl, catId)
            if (result is SyncFeedResult.Success) imported++
        }
        imported
    }

    suspend fun exportOpml(): String = withContext(Dispatchers.IO) {
        val feeds = feedsWithCounts.first()
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\">\n")
        sb.append("  <head><title>FolioCast Subscriptions</title></head>\n")
        sb.append("  <body>\n")
        val grouped = feeds.groupBy { it.categoryName ?: "未分类" }
        for ((catName, items) in grouped) {
            val safeCat = escapeXml(catName)
            sb.append("    <outline text=\"$safeCat\" title=\"$safeCat\">\n")
            for (item in items) {
                val safeTitle = escapeXml(item.feed.title)
                val safeUrl = escapeXml(item.feed.url)
                sb.append("      <outline type=\"rss\" text=\"$safeTitle\" title=\"$safeTitle\" xmlUrl=\"$safeUrl\" />\n")
            }
            sb.append("    </outline>\n")
        }
        sb.append("  </body>\n")
        sb.append("</opml>")
        sb.toString()
    }

    private suspend fun saveParsedContent(
        feed: FeedEntity,
        parsed: com.example.data.network.ParsedFeedResult
    ) {
        if (parsed.articles.isNotEmpty()) {
            val entities = parsed.articles.map { item ->
                ArticleEntity(
                    feedId = feed.id,
                    guid = item.guid,
                    title = item.title,
                    author = item.author,
                    link = item.link,
                    summary = item.summary,
                    contentHtml = item.contentHtml,
                    plainText = item.plainText,
                    imageUrl = item.imageUrl,
                    publishedAt = item.publishedAt,
                    readingMinutes = item.readingMinutes
                )
            }
            articleDao.upsertPreservingState(entities)
        }
        if (parsed.episodes.isNotEmpty()) {
            val entities = parsed.episodes.map { ep ->
                EpisodeEntity(
                    feedId = feed.id,
                    guid = ep.guid,
                    title = ep.title,
                    description = ep.description,
                    mediaUrl = ep.mediaUrl,
                    mimeType = ep.mimeType,
                    isVideo = ep.isVideo,
                    imageUrl = ep.imageUrl,
                    durationMs = ep.durationMs,
                    publishedAt = ep.publishedAt,
                    transcriptUrl = ep.transcriptUrl,
                    transcriptType = ep.transcriptType
                )
            }
            episodeDao.upsertPreservingState(entities)
        }
    }

    suspend fun applyPodcastAutoDownload(feed: FeedEntity) {
        if (!feed.autoDownloadEnabled) return
        val userSettings = preferences.settings.first()
        if (userSettings.wifiOnlyAutoDownload && !isUnmeteredWifiConnected()) {
            return
        }
        MediaDownloadContainer.updateNetworkRequirements(context, userSettings.wifiOnlyAutoDownload)

        val limit = feed.maxKeepDownloads.coerceAtLeast(1)
        val latestEpisodes = episodeDao.getLatestEpisodesForFeed(feed.id, limit)
        for (ep in latestEpisodes) {
            if (!ep.isPlayed && ep.downloadState == DownloadState.NONE) {
                MediaDownloadContainer.enqueueDownload(context, ep.id, ep.mediaUrl, ep.title)
            }
        }

        // Prune old cached episodes exceeding retention limit (prefer played episodes first)
        val allCached = episodeDao.getCachedOrQueuedForFeed(feed.id)
        if (allCached.size > limit) {
            val keepIds = latestEpisodes.map { it.id }.toSet()
            val candidatesToRemove = allCached
                .filter { it.id !in keepIds }
                .sortedWith(compareByDescending<EpisodeEntity> { it.isPlayed }.thenBy { it.publishedAt })
            val excessCount = allCached.size - limit
            candidatesToRemove.take(excessCount).forEach { oldEp ->
                MediaDownloadContainer.removeDownload(context, oldEp.id, oldEp.mediaUrl)
            }
        }
    }

    private fun isUnmeteredWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private sealed class FetchXmlOutcome {
        data class Success(val body: String, val etag: String?, val lastModified: String?) : FetchXmlOutcome()
        data object NotModified : FetchXmlOutcome()
        data class Error(val message: String) : FetchXmlOutcome()
    }

    private fun fetchXmlBody(url: String, etag: String?, lastModified: String?): FetchXmlOutcome {
        return try {
            val builder = Request.Builder().url(url)
            if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)
            if (!lastModified.isNullOrBlank()) builder.header("If-Modified-Since", lastModified)
            httpClient.newCall(builder.build()).execute().use { resp ->
                if (resp.code == 304) return FetchXmlOutcome.NotModified
                if (!resp.isSuccessful) {
                    return FetchXmlOutcome.Error("HTTP ${resp.code} 请求失败")
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return FetchXmlOutcome.Error("返回内容为空")
                FetchXmlOutcome.Success(
                    body = body,
                    etag = resp.header("ETag"),
                    lastModified = resp.header("Last-Modified")
                )
            }
        } catch (e: Exception) {
            FetchXmlOutcome.Error(e.localizedMessage ?: "网络连接异常")
        }
    }

    private fun normalizeFeedUrl(input: String): String {
        val trimmed = input.trim()
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }
}
