package com.example.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.EpisodeWithFeed
import com.example.data.local.FolioCastDatabase
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val currentEpisodeId: Long? = null,
    val title: String = "",
    val feedTitle: String = "",
    val artworkUrl: String? = null,
    val isVideo: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val embeddedCueText: String? = null,
    val sleepTimerRemainingMinutes: Int? = null
)

@OptIn(UnstableApi::class)
class PlaybackController(context: Context) {

    private val appContext = context.applicationContext
    private val episodeDao = FolioCastDatabase.getInstance(appContext).episodeDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var lastSavedPositionMs = -1L

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startProgressLoop()
            } else {
                persistCurrentPosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController ?: return
            _state.update {
                it.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    durationMs = controller.duration.coerceAtLeast(it.durationMs)
                )
            }
            if (playbackState == Player.STATE_ENDED) {
                val epId = _state.value.currentEpisodeId
                if (epId != null) {
                    scope.launch(Dispatchers.IO) {
                        episodeDao.setPlayed(epId, true)
                    }
                }
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            val text = cueGroup.cues
                .mapNotNull { it.text?.toString()?.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .takeIf { it.isNotEmpty() }
            _state.update { it.copy(embeddedCueText = text) }
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, PodcastPlaybackService::class.java)
        )
        val future = MediaController.Builder(appContext, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull() ?: return@addListener
            mediaController = controller
            controller.addListener(playerListener)
            syncFromPlayer(controller)
        }, ContextCompat.getMainExecutor(appContext))
    }

    fun getPlayer(): Player? = mediaController

    fun playEpisode(episodeWithFeed: EpisodeWithFeed) {
        connect()
        val ep = episodeWithFeed.episode
        _state.update {
            it.copy(
                currentEpisodeId = ep.id,
                title = ep.title,
                feedTitle = episodeWithFeed.feedTitle,
                artworkUrl = ep.imageUrl ?: episodeWithFeed.feedImageUrl,
                isVideo = ep.isVideo,
                positionMs = ep.positionMs,
                durationMs = ep.durationMs,
                embeddedCueText = null
            )
        }

        val controller = mediaController
        if (controller != null) {
            loadAndPlayOnController(controller, episodeWithFeed)
        } else {
            controllerFuture?.addListener({
                mediaController?.let { loadAndPlayOnController(it, episodeWithFeed) }
            }, ContextCompat.getMainExecutor(appContext))
        }
    }

    private fun loadAndPlayOnController(controller: MediaController, item: EpisodeWithFeed) {
        val ep = item.episode
        val currentId = controller.currentMediaItem?.mediaId?.toLongOrNull()
        if (currentId == ep.id) {
            if (!controller.isPlaying) {
                controller.play()
            }
            return
        }

        val extras = Bundle().apply {
            putLong("episodeId", ep.id)
            putBoolean("isVideo", ep.isVideo)
        }
        val artwork = (ep.imageUrl ?: item.feedImageUrl)?.let { Uri.parse(it) }
        val metadata = MediaMetadata.Builder()
            .setTitle(ep.title)
            .setArtist(item.feedTitle)
            .setArtworkUri(artwork)
            .setExtras(extras)
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId(ep.id.toString())
            .setUri(ep.mediaUrl)
            .setMediaMetadata(metadata)
            .build()

        controller.setMediaItem(mediaItem, ep.positionMs.coerceAtLeast(0L))
        controller.prepare()
        controller.play()
        startProgressLoop()
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        controller.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
        persistCurrentPosition()
    }

    fun seekBy(deltaMs: Long) {
        val controller = mediaController ?: return
        val target = (controller.currentPosition + deltaMs).coerceIn(
            0L,
            controller.duration.coerceAtLeast(controller.currentPosition + deltaMs)
        )
        seekTo(target)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 3.0f)
        mediaController?.playbackParameters = PlaybackParameters(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingMinutes = null) }
            return
        }
        _state.update { it.copy(sleepTimerRemainingMinutes = minutes) }
        sleepTimerJob = scope.launch {
            var remaining = minutes
            while (remaining > 0 && isActive) {
                delay(60_000L)
                remaining--
                _state.update { it.copy(sleepTimerRemainingMinutes = if (remaining > 0) remaining else null) }
            }
            mediaController?.pause()
        }
    }

    private fun syncFromPlayer(controller: MediaController) {
        val mediaItem = controller.currentMediaItem ?: return
        val epId = mediaItem.mediaId.toLongOrNull()
        _state.update {
            it.copy(
                currentEpisodeId = epId,
                title = mediaItem.mediaMetadata.title?.toString() ?: it.title,
                feedTitle = mediaItem.mediaMetadata.artist?.toString() ?: it.feedTitle,
                artworkUrl = mediaItem.mediaMetadata.artworkUri?.toString() ?: it.artworkUrl,
                isVideo = mediaItem.mediaMetadata.extras?.getBoolean("isVideo") ?: it.isVideo,
                isPlaying = controller.isPlaying,
                positionMs = controller.currentPosition.coerceAtLeast(0L),
                durationMs = controller.duration.coerceAtLeast(0L),
                playbackSpeed = controller.playbackParameters.speed
            )
        }
        if (controller.isPlaying) {
            startProgressLoop()
        }
    }

    private fun startProgressLoop() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.coerceAtLeast(0L)
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = if (dur > 0L) dur else it.durationMs,
                            isPlaying = controller.isPlaying
                        )
                    }
                    if (kotlin.math.abs(pos - lastSavedPositionMs) >= 3_000L) {
                        persistCurrentPosition()
                    }
                }
                delay(500L)
            }
        }
    }

    private fun persistCurrentPosition() {
        val controller = mediaController ?: return
        val epId = _state.value.currentEpisodeId ?: return
        val pos = controller.currentPosition.coerceAtLeast(0L)
        val dur = controller.duration.coerceAtLeast(0L)
        lastSavedPositionMs = pos
        scope.launch(Dispatchers.IO) {
            episodeDao.updatePlaybackPosition(epId, pos, dur)
        }
    }

    fun release() {
        progressJob?.cancel()
        sleepTimerJob?.cancel()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
    }
}
