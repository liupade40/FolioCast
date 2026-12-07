package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.DownloadState
import com.example.data.local.EpisodeWithFeed
import com.example.data.local.SubtitleCueEntity
import com.example.data.local.SubtitleSource
import com.example.media.AsrModelSpec
import com.example.media.PlaybackUiState
import com.example.media.SubtitleGenerationState
import com.example.ui.OperationStatus
import com.example.ui.components.OfflineBadge
import com.example.ui.components.formatDurationShort

@androidx.annotation.OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastPlayerScreen(
    episode: EpisodeWithFeed?,
    cues: List<SubtitleCueEntity>,
    playbackState: PlaybackUiState,
    subtitleGenState: SubtitleGenerationState,
    asrModels: List<AsrModelSpec>,
    status: OperationStatus,
    player: Player?,
    onBack: () -> Unit,
    onPlayEpisode: (EpisodeWithFeed) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSleepTimerChange: (Int?) -> Unit,
    onToggleDownload: (EpisodeWithFeed) -> Unit,
    onToggleStar: (EpisodeWithFeed) -> Unit,
    onLoadRssTranscript: (Long) -> Unit,
    onTranslateSubtitles: (Long) -> Unit,
    onGenerateSubtitlesFromAudio: (EpisodeWithFeed, String) -> Unit,
    onCancelSubtitleGeneration: () -> Unit
) {
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showTimerMenu by remember { mutableStateOf(false) }
    var showAsrLangMenu by remember { mutableStateOf(false) }
    var showShownotes by remember { mutableStateOf(false) }
    var showRemoveCacheDialog by remember { mutableStateOf(false) }

    // Entering episode details does NOT auto-play; only fetches text transcript if present in RSS
    LaunchedEffect(episode?.episode?.id) {
        val ep = episode?.episode ?: return@LaunchedEffect
        if (!ep.transcriptUrl.isNullOrBlank() && !ep.localTranscriptLoaded) {
            onLoadRssTranscript(ep.id)
        }
    }

    if (episode == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val ep = episode.episode
    val isThisEpisodeActive = playbackState.currentEpisodeId == ep.id
    val displayPos = if (isThisEpisodeActive) playbackState.positionMs else ep.positionMs
    val displayDur = (if (isThisEpisodeActive) playbackState.durationMs else ep.durationMs).coerceAtLeast(1L)

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    val sliderFraction = if (isScrubbing) scrubValue else (displayPos.toFloat() / displayDur.toFloat()).coerceIn(0f, 1f)

    val activeCueIndex = remember(cues, displayPos, isThisEpisodeActive) {
        if (!isThisEpisodeActive && displayPos == 0L) -1
        else cues.indexOfLast { displayPos >= it.startMs && displayPos <= it.endMs + 800L }
            .takeIf { it >= 0 }
            ?: cues.indexOfLast { displayPos >= it.startMs }
    }
    val cueListState = rememberLazyListState()
    LaunchedEffect(activeCueIndex) {
        if (activeCueIndex >= 0 && activeCueIndex < cues.size && isThisEpisodeActive) {
            cueListState.animateScrollToItem(activeCueIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("player_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            title = {
                Column {
                    Text(
                        text = episode.feedTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (ep.downloadState == DownloadState.COMPLETED) {
                        Text(
                            text = "离线本地直读",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            },
            actions = {
                IconButton(onClick = { onToggleStar(episode) }) {
                    Icon(
                        imageVector = if (ep.isStarred) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = "收藏"
                    )
                }
                IconButton(
                    onClick = {
                        val isCachedOrPending = ep.downloadState == DownloadState.COMPLETED ||
                            ep.downloadState == DownloadState.DOWNLOADING ||
                            ep.downloadState == DownloadState.QUEUED
                        if (isCachedOrPending) {
                            showRemoveCacheDialog = true
                        } else {
                            onToggleDownload(episode)
                        }
                    },
                    modifier = Modifier.testTag("player_download_button")
                ) {
                    Icon(
                        imageVector = if (ep.downloadState == DownloadState.COMPLETED) Icons.Filled.CloudDone else Icons.Filled.Download,
                        contentDescription = if (ep.downloadState == DownloadState.COMPLETED) "删除本地音频缓存" else "下载离线收听",
                        tint = if (ep.downloadState == DownloadState.COMPLETED) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        )

        if (showRemoveCacheDialog) {
            AlertDialog(
                onDismissRequest = { showRemoveCacheDialog = false },
                title = { Text("删除本地音频缓存") },
                text = {
                    Text("确定要删除「${ep.title}」的本地离线音频缓存吗？节目条目、播放进度和已生成的字幕仍会保留。")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onToggleDownload(episode)
                            showRemoveCacheDialog = false
                        },
                        modifier = Modifier.testTag("confirm_remove_cache_button")
                    ) {
                        Text("确认删除")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRemoveCacheDialog = false }) {
                        Text("取消")
                    }
                }
            )
        }

        LazyColumn(
            state = cueListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "player_header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (ep.isVideo && player != null && isThisEpisodeActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        this.player = player
                                    }
                                },
                                update = { pv ->
                                    if (pv.player !== player) pv.player = player
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = ep.imageUrl ?: episode.feedImageUrl,
                                contentDescription = ep.title,
                                placeholder = painterResource(R.drawable.img_podcast_fallback),
                                error = painterResource(R.drawable.img_podcast_fallback),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(210.dp)
                                    .clip(RoundedCornerShape(22.dp))
                            )
                        }
                    }

                    Text(
                        text = ep.title,
                        style = MaterialTheme.typography.headlineSmall
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (ep.downloadState == DownloadState.COMPLETED) OfflineBadge("本地音频就绪")
                        if (ep.description.isNotBlank()) {
                            TextButton(
                                onClick = { showShownotes = !showShownotes },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(if (showShownotes) "收起 Shownotes" else "查看 Shownotes")
                            }
                        }
                    }

                    if (showShownotes && ep.description.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = ep.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    // Scrubber
                    Column {
                        Slider(
                            value = sliderFraction,
                            enabled = isThisEpisodeActive,
                            onValueChange = {
                                isScrubbing = true
                                scrubValue = it
                            },
                            onValueChangeFinished = {
                                val target = (scrubValue * displayDur).toLong()
                                onSeekTo(target)
                                isScrubbing = false
                            },
                            modifier = Modifier.testTag("player_seek_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatDurationShort(if (isScrubbing) (scrubValue * displayDur).toLong() else displayPos),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatDurationShort(displayDur),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Transport Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            TextButton(
                                onClick = { showSpeedMenu = true },
                                modifier = Modifier.testTag("player_speed_button")
                            ) {
                                Text("${playbackState.playbackSpeed}x", style = MaterialTheme.typography.labelLarge)
                            }
                            DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                                listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                    DropdownMenuItem(
                                        text = { Text("${spd}x") },
                                        onClick = {
                                            onSpeedChange(spd)
                                            showSpeedMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { if (isThisEpisodeActive) onSeekBy(-15_000L) },
                            modifier = Modifier.size(48.dp).testTag("player_seek_back")
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "快退15秒", modifier = Modifier.size(30.dp))
                        }

                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable {
                                    if (isThisEpisodeActive) onTogglePlayPause() else onPlayEpisode(episode)
                                }
                                .testTag("player_play_pause_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (playbackState.isBuffering && isThisEpisodeActive) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.5.dp
                                )
                            } else {
                                Icon(
                                    imageVector = if (isThisEpisodeActive && playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = "播放/暂停",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = { if (isThisEpisodeActive) onSeekBy(30_000L) },
                            modifier = Modifier.size(48.dp).testTag("player_seek_forward")
                        ) {
                            Icon(Icons.Rounded.Forward30, contentDescription = "快进30秒", modifier = Modifier.size(30.dp))
                        }

                        Box {
                            IconButton(onClick = { showTimerMenu = true }) {
                                Icon(
                                    Icons.Filled.Timer,
                                    contentDescription = "睡眠定时",
                                    tint = if (playbackState.sleepTimerRemainingMinutes != null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                            DropdownMenu(expanded = showTimerMenu, onDismissRequest = { showTimerMenu = false }) {
                                listOf(15, 30, 60, null).forEach { mins ->
                                    DropdownMenuItem(
                                        text = { Text(if (mins == null) "关闭定时" else "$mins 分钟后暂停") },
                                        onClick = {
                                            onSleepTimerChange(mins)
                                            showTimerMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    // Direct Audio Decoding Local Subtitles & ML Kit Translation Toolbar
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("本地音频字幕与翻译", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.weight(1f))
                            if (cues.isNotEmpty()) {
                                Text(
                                    "${cues.size} 条",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!ep.transcriptUrl.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = { onLoadRssTranscript(ep.id) },
                                    enabled = !status.isLoadingTranscript,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("load_rss_transcript_button")
                                ) {
                                    if (status.isLoadingTranscript) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text("RSS字幕", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }

                            Box {
                                val isThisGenerating = subtitleGenState.isGenerating && subtitleGenState.activeEpisodeId == ep.id
                                FilledTonalButton(
                                    onClick = {
                                        if (isThisGenerating) {
                                            onCancelSubtitleGeneration()
                                        } else {
                                            showAsrLangMenu = true
                                        }
                                    },
                                    enabled = !subtitleGenState.isGenerating || isThisGenerating,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("generate_subtitles_button")
                                ) {
                                    Icon(
                                        imageVector = if (isThisGenerating) Icons.Filled.Close else Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (isThisGenerating) "取消识别" else "音频生成字幕")
                                }

                                DropdownMenu(expanded = showAsrLangMenu, onDismissRequest = { showAsrLangMenu = false }) {
                                    asrModels.forEach { modelSpec ->
                                        val installed = subtitleGenState.installedModelLangs.contains(modelSpec.langCode)
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        text = if (installed) "${modelSpec.displayName} · 已离线"
                                                        else "${modelSpec.displayName} · 首次下载 ${modelSpec.sizeLabel}",
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                    Text(
                                                        text = modelSpec.subtitle,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            },
                                            onClick = {
                                                showAsrLangMenu = false
                                                onGenerateSubtitlesFromAudio(episode, modelSpec.langCode)
                                            }
                                        )
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = { onTranslateSubtitles(ep.id) },
                                enabled = cues.isNotEmpty() && !status.isTranslatingSubtitles,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("translate_subtitles_button")
                            ) {
                                if (status.isTranslatingSubtitles) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    val prog = status.subtitleTranslationProgress
                                    Text(if (prog != null && prog.second > 0) "${prog.first}/${prog.second}" else "翻译中")
                                } else {
                                    Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("离线翻译")
                                }
                            }
                        }

                        if (subtitleGenState.isGenerating && subtitleGenState.activeEpisodeId == ep.id) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = subtitleGenState.statusText,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    val barProgress = if (subtitleGenState.downloadingModelLang != null) {
                                        subtitleGenState.modelDownloadProgress
                                    } else {
                                        subtitleGenState.progress
                                    }
                                    LinearProgressIndicator(
                                        progress = { barProgress.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        if (!subtitleGenState.errorMessage.isNullOrBlank()) {
                            Text(
                                text = subtitleGenState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (cues.isEmpty()) {
                item(key = "empty_cues") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("尚无时间轴字幕", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (!ep.transcriptUrl.isNullOrBlank()) {
                                    "该单集附带 RSS 字幕文件，正在加载或可点击「RSS字幕」拉取，也可点击「音频生成字幕」选择 SenseVoice 高精度引擎离线生成。"
                                } else {
                                    "点击「音频生成字幕」，推荐选择 SenseVoice 高精度引擎直接解码音频离线生成带标点时间轴字幕（无需录音权限），随后可用 ML Kit 离线翻译。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(cues, key = { _, cue -> cue.id }) { idx, cue ->
                    val isActive = idx == activeCueIndex
                    val sourceLabel = when (cue.sourceType) {
                        SubtitleSource.RSS_TRANSCRIPT -> "RSS"
                        SubtitleSource.EMBEDDED_TRACK -> "内嵌"
                        else -> "音频识别"
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (!isThisEpisodeActive) {
                                    onPlayEpisode(episode)
                                }
                                onSeekTo(cue.startMs)
                            },
                        color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (isActive) 1.5.dp else 1.dp,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = formatDurationShort(cue.startMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = cue.originalText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (!cue.translatedText.isNullOrBlank()) {
                                Text(
                                    text = cue.translatedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}
