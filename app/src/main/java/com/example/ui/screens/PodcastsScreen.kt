package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.CategoryWithCount
import com.example.data.local.DownloadState
import com.example.data.local.EpisodeWithFeed
import com.example.media.PlaybackUiState
import com.example.ui.OperationStatus
import com.example.ui.PodcastFilterState
import com.example.ui.components.CategoryFilterStrip
import com.example.ui.components.OfflineBadge
import com.example.ui.components.formatDurationShort
import com.example.ui.components.formatRelativeDate

@Composable
fun PodcastsScreen(
    episodes: List<EpisodeWithFeed>,
    downloadQueue: List<EpisodeWithFeed>,
    categories: List<CategoryWithCount>,
    filter: PodcastFilterState,
    playbackState: PlaybackUiState,
    status: OperationStatus,
    wifiOnlyAutoDownload: Boolean,
    onSelectCategory: (Long?) -> Unit,
    onToggleDownloadedOnly: () -> Unit,
    onToggleStarredOnly: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSyncAll: () -> Unit,
    onOpenAddFeed: () -> Unit,
    onImportStarterFeeds: () -> Unit,
    onPlayOrToggleEpisode: (EpisodeWithFeed) -> Unit,
    onOpenEpisodePlayer: (Long) -> Unit,
    onToggleDownload: (EpisodeWithFeed) -> Unit,
    onToggleStar: (EpisodeWithFeed) -> Unit
) {
    var showSearch by remember { mutableStateOf(false) }
    var episodePendingRemoveCache by remember { mutableStateOf<EpisodeWithFeed?>(null) }
    val activeDownloads = remember(downloadQueue) {
        downloadQueue.filter {
            it.episode.downloadState == DownloadState.QUEUED || it.episode.downloadState == DownloadState.DOWNLOADING
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "声播剧集",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = if (wifiOnlyAutoDownload) "仅 Wi-Fi 自动离线最新剧集" else "允许任意网络自动缓存",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { showSearch = !showSearch },
                modifier = Modifier.testTag("search_podcasts_button")
            ) {
                Icon(
                    imageVector = if (showSearch) Icons.Outlined.Close else Icons.Filled.Search,
                    contentDescription = "搜索播客"
                )
            }
            IconButton(
                onClick = onSyncAll,
                enabled = !status.isSyncing,
                modifier = Modifier.testTag("sync_podcasts_button")
            ) {
                if (status.isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = "同步播客")
                }
            }
            IconButton(
                onClick = onOpenAddFeed,
                modifier = Modifier.testTag("add_podcast_feed_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "添加播客源")
            }
        }

        AnimatedVisibility(visible = showSearch) {
            OutlinedTextField(
                value = filter.query,
                onValueChange = onSearchChange,
                placeholder = { Text("搜索单集名称或播客节目…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("podcast_search_input")
            )
        }

        CategoryFilterStrip(
            categories = categories,
            selectedCategoryId = filter.categoryId,
            onSelectCategory = onSelectCategory
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = filter.onlyDownloaded,
                onClick = onToggleDownloadedOnly,
                label = { Text("已离线缓存") },
                modifier = Modifier.testTag("filter_downloaded_chip")
            )
            FilterChip(
                selected = filter.onlyStarred,
                onClick = onToggleStarredOnly,
                label = { Text("已收藏") },
                modifier = Modifier.testTag("filter_podcast_starred_chip")
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${episodes.size} 集",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (activeDownloads.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "正在后台缓存 ${activeDownloads.size} 个播客单集…",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    val first = activeDownloads.first().episode
                    LinearProgressIndicator(
                        progress = { first.downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp))

        if (episodes.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.img_podcast_fallback),
                    contentDescription = "播客黑胶插画",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(160.dp)
                        .clip(RoundedCornerShape(24.dp))
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text("暂无播客单集", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "订阅支持音频或视频 enclosure 的播客 RSS 源，最新剧集将在 Wi-Fi 下自动缓存至本地。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onOpenAddFeed) { Text("添加播客源") }
                    FilledTonalButton(onClick = onImportStarterFeeds, enabled = !status.isSyncing) {
                        Text("导入示例播客")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(episodes, key = { it.episode.id }) { item ->
                    val isCurrent = playbackState.currentEpisodeId == item.episode.id
                    EpisodeCard(
                        item = item,
                        isCurrentPlaying = isCurrent && playbackState.isPlaying,
                        onOpenDetail = { onOpenEpisodePlayer(item.episode.id) },
                        onPlayToggle = { onPlayOrToggleEpisode(item) },
                        onToggleDownload = {
                            val state = item.episode.downloadState
                            if (state == DownloadState.COMPLETED ||
                                state == DownloadState.DOWNLOADING ||
                                state == DownloadState.QUEUED
                            ) {
                                episodePendingRemoveCache = item
                            } else {
                                onToggleDownload(item)
                            }
                        },
                        onToggleStar = { onToggleStar(item) }
                    )
                }
            }
        }
    }

    episodePendingRemoveCache?.let { target ->
        AlertDialog(
            onDismissRequest = { episodePendingRemoveCache = null },
            title = { Text("删除本地音频缓存") },
            text = {
                Text("确定要删除「${target.episode.title}」的本地离线音频缓存吗？节目条目、播放进度和已生成的字幕仍会保留。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onToggleDownload(target)
                        episodePendingRemoveCache = null
                    }
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { episodePendingRemoveCache = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun EpisodeCard(
    item: EpisodeWithFeed,
    isCurrentPlaying: Boolean,
    onOpenDetail: () -> Unit,
    onPlayToggle: () -> Unit,
    onToggleDownload: () -> Unit,
    onToggleStar: () -> Unit
) {
    val ep = item.episode
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenDetail)
            .testTag("episode_card_${ep.id}"),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = ep.imageUrl ?: item.feedImageUrl,
                    contentDescription = ep.title,
                    placeholder = painterResource(R.drawable.img_podcast_fallback),
                    error = painterResource(R.drawable.img_podcast_fallback),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = item.feedTitle,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (ep.isVideo) {
                            Icon(
                                Icons.Filled.Videocam,
                                contentDescription = "视频播客",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        if (!ep.transcriptUrl.isNullOrBlank() || ep.localTranscriptLoaded) {
                            Icon(
                                Icons.Filled.Subtitles,
                                contentDescription = "支持字幕",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Text(
                        text = ep.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(formatRelativeDate(ep.publishedAt))
                            if (ep.durationMs > 0L) append(" · ${formatDurationShort(ep.durationMs)}")
                            if (ep.positionMs > 5_000L && !ep.isPlayed) {
                                append(" · 已播 ${formatDurationShort(ep.positionMs)}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (ep.downloadState == DownloadState.DOWNLOADING || ep.downloadState == DownloadState.QUEUED) {
                LinearProgressIndicator(
                    progress = { ep.downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (ep.downloadState) {
                    DownloadState.COMPLETED -> OfflineBadge("已离线可听")
                    DownloadState.DOWNLOADING -> Text(
                        "缓存中 ${(ep.downloadProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    DownloadState.QUEUED -> Text(
                        "等待 Wi-Fi 缓存",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DownloadState.FAILED -> Text(
                        "下载失败，点击重试",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    else -> Text(
                        "在线流式 / 点击缓存",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (ep.isStarred) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = "收藏单集",
                        tint = if (ep.isStarred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onToggleDownload,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("episode_download_${ep.id}")
                ) {
                    Icon(
                        imageVector = if (ep.downloadState == DownloadState.COMPLETED) Icons.Filled.CloudDone else Icons.Filled.Download,
                        contentDescription = if (ep.downloadState == DownloadState.COMPLETED) "删除本地缓存" else "下载离线收听",
                        tint = if (ep.downloadState == DownloadState.COMPLETED) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onPlayToggle)
                        .testTag("play_episode_${ep.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isCurrentPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isCurrentPlaying) "暂停" else "播放",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}
