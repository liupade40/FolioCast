package com.example.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import com.example.data.local.DownloadState
import com.example.data.local.FolioCastDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
object MediaDownloadContainer {
    const val DOWNLOAD_NOTIFICATION_CHANNEL_ID = "foliocast_download_channel"
    const val PLAYBACK_NOTIFICATION_CHANNEL_ID = "foliocast_playback_channel"

    @Volatile
    private var databaseProvider: StandaloneDatabaseProvider? = null

    @Volatile
    private var downloadCache: SimpleCache? = null

    @Volatile
    private var downloadManager: DownloadManager? = null

    @Volatile
    private var downloadNotificationHelper: DownloadNotificationHelper? = null

    @Volatile
    private var okHttpClient: OkHttpClient? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var progressPollingJob: Job? = null

    fun getOkHttpClient(): OkHttpClient {
        return okHttpClient ?: synchronized(this) {
            okHttpClient ?: OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder()
                        .header("User-Agent", "FolioCast/1.0 (Android RSS & Podcast Reader)")
                        .build()
                    chain.proceed(req)
                }
                .build()
                .also { okHttpClient = it }
        }
    }

    private fun getDatabaseProvider(context: Context): StandaloneDatabaseProvider {
        return databaseProvider ?: synchronized(this) {
            databaseProvider ?: StandaloneDatabaseProvider(context.applicationContext)
                .also { databaseProvider = it }
        }
    }

    fun getDownloadCache(context: Context): Cache {
        return downloadCache ?: synchronized(this) {
            downloadCache ?: run {
                val downloadDirectory = File(context.applicationContext.filesDir, "podcast_media_cache")
                if (!downloadDirectory.exists()) downloadDirectory.mkdirs()
                SimpleCache(
                    downloadDirectory,
                    NoOpCacheEvictor(),
                    getDatabaseProvider(context)
                ).also { downloadCache = it }
            }
        }
    }

    fun getHttpDataSourceFactory(): DataSource.Factory {
        return OkHttpDataSource.Factory(getOkHttpClient())
    }

    fun getReadOnlyCacheDataSourceFactory(context: Context): DataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(getDownloadCache(context))
            .setUpstreamDataSourceFactory(getHttpDataSourceFactory())
            .setCacheWriteDataSinkFactory(null)
    }

    fun getDownloadManager(context: Context): DownloadManager {
        return downloadManager ?: synchronized(this) {
            downloadManager ?: run {
                val appContext = context.applicationContext
                val manager = DownloadManager(
                    appContext,
                    getDatabaseProvider(appContext),
                    getDownloadCache(appContext),
                    getHttpDataSourceFactory(),
                    Executors.newFixedThreadPool(3)
                ).apply {
                    maxParallelDownloads = 2
                    requirements = Requirements(Requirements.NETWORK)
                }
                attachRoomSyncListener(appContext, manager)
                manager.also { downloadManager = it }
            }
        }
    }

    fun getDownloadNotificationHelper(context: Context): DownloadNotificationHelper {
        return downloadNotificationHelper ?: synchronized(this) {
            downloadNotificationHelper ?: DownloadNotificationHelper(
                context.applicationContext,
                DOWNLOAD_NOTIFICATION_CHANNEL_ID
            ).also { downloadNotificationHelper = it }
        }
    }

    private fun attachRoomSyncListener(appContext: Context, manager: DownloadManager) {
        val episodeDao = FolioCastDatabase.getInstance(appContext).episodeDao()
        manager.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(
                downloadManager: DownloadManager,
                download: Download,
                finalException: Exception?
            ) {
                val mappedState = mapState(download.state)
                val progress = (download.percentDownloaded / 100f).coerceIn(0f, 1f)
                scope.launch {
                    episodeDao.updateDownloadStateByUrl(
                        mediaUrl = download.request.uri.toString(),
                        state = mappedState,
                        progress = if (mappedState == DownloadState.COMPLETED) 1f else progress
                    )
                }
                ensurePollingProgress(appContext, downloadManager)
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                scope.launch {
                    episodeDao.updateDownloadStateByUrl(
                        mediaUrl = download.request.uri.toString(),
                        state = DownloadState.NONE,
                        progress = 0f
                    )
                }
            }
        })
    }

    private fun ensurePollingProgress(appContext: Context, manager: DownloadManager) {
        if (progressPollingJob?.isActive == true) return
        val episodeDao = FolioCastDatabase.getInstance(appContext).episodeDao()
        progressPollingJob = scope.launch {
            while (isActive) {
                val active = manager.currentDownloads
                if (active.isEmpty()) break
                for (dl in active) {
                    val mapped = mapState(dl.state)
                    val progress = (dl.percentDownloaded / 100f).coerceIn(0f, 1f)
                    episodeDao.updateDownloadStateByUrl(
                        mediaUrl = dl.request.uri.toString(),
                        state = mapped,
                        progress = progress
                    )
                }
                delay(750L)
            }
        }
    }

    private fun mapState(media3State: Int): Int = when (media3State) {
        Download.STATE_QUEUED -> DownloadState.QUEUED
        Download.STATE_DOWNLOADING, Download.STATE_RESTARTING -> DownloadState.DOWNLOADING
        Download.STATE_COMPLETED -> DownloadState.COMPLETED
        Download.STATE_FAILED -> DownloadState.FAILED
        Download.STATE_STOPPED -> DownloadState.QUEUED
        else -> DownloadState.NONE
    }

    fun enqueueDownload(context: Context, episodeId: Long, mediaUrl: String, title: String) {
        val appContext = context.applicationContext
        val uri = Uri.parse(mediaUrl)
        val request = DownloadRequest.Builder(mediaUrl, uri)
            .setData(title.toByteArray(Charsets.UTF_8))
            .build()
        scope.launch {
            FolioCastDatabase.getInstance(appContext).episodeDao()
                .updateDownloadState(episodeId, DownloadState.QUEUED, 0f)
        }
        DownloadService.sendAddDownload(
            appContext,
            PodcastDownloadService::class.java,
            request,
            /* foreground= */ false
        )
    }

    fun removeDownload(context: Context, episodeId: Long, mediaUrl: String) {
        val appContext = context.applicationContext
        DownloadService.sendRemoveDownload(
            appContext,
            PodcastDownloadService::class.java,
            mediaUrl,
            /* foreground= */ false
        )
        scope.launch {
            FolioCastDatabase.getInstance(appContext).episodeDao()
                .updateDownloadState(episodeId, DownloadState.NONE, 0f)
        }
    }

    fun updateNetworkRequirements(context: Context, wifiOnly: Boolean) {
        val requirements = if (wifiOnly) {
            Requirements(Requirements.NETWORK_UNMETERED)
        } else {
            Requirements(Requirements.NETWORK)
        }
        getDownloadManager(context).requirements = requirements
        DownloadService.sendSetRequirements(
            context.applicationContext,
            PodcastDownloadService::class.java,
            requirements,
            /* foreground= */ false
        )
    }

    fun getDownloadedCacheBytes(context: Context): Long {
        val dir = File(context.applicationContext.filesDir, "podcast_media_cache")
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearAllDownloads(context: Context) {
        val appContext = context.applicationContext
        DownloadService.sendRemoveAllDownloads(
            appContext,
            PodcastDownloadService::class.java,
            /* foreground= */ false
        )
    }
}
