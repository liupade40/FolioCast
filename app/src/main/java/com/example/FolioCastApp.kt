package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.example.data.local.FolioCastDatabase
import com.example.data.prefs.UserPreferences
import com.example.data.repository.FeedSyncRepository
import com.example.data.repository.SubtitleTranslationRepository
import com.example.media.MediaDownloadContainer
import com.example.media.PlaybackController
import com.example.worker.FeedSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class FolioCastApp : Application() {

    lateinit var database: FolioCastDatabase
        private set
    lateinit var userPreferences: UserPreferences
        private set
    lateinit var feedSyncRepository: FeedSyncRepository
        private set
    lateinit var subtitleTranslationRepository: SubtitleTranslationRepository
        private set
    lateinit var playbackController: PlaybackController
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        database = FolioCastDatabase.getInstance(this)
        userPreferences = UserPreferences(this)
        feedSyncRepository = FeedSyncRepository(this, database, userPreferences)
        subtitleTranslationRepository = SubtitleTranslationRepository(this, database)
        playbackController = PlaybackController(this)

        appScope.launch {
            val settings = userPreferences.settings.first()
            MediaDownloadContainer.updateNetworkRequirements(
                this@FolioCastApp,
                settings.wifiOnlyAutoDownload
            )
            FeedSyncWorker.schedulePeriodicSync(
                this@FolioCastApp,
                settings.syncIntervalHours,
                settings.wifiOnlyAutoDownload
            )
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val downloadChannel = NotificationChannel(
                MediaDownloadContainer.DOWNLOAD_NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_download),
                NotificationManager.IMPORTANCE_LOW
            )
            val playbackChannel = NotificationChannel(
                MediaDownloadContainer.PLAYBACK_NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(downloadChannel)
            manager.createNotificationChannel(playbackChannel)
        }
    }
}
