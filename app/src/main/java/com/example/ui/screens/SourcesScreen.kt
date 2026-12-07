package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CategoryEntity
import com.example.data.local.CategoryWithCount
import com.example.data.local.FeedType
import com.example.data.local.FeedWithCounts
import com.example.ui.OperationStatus
import com.example.ui.components.formatRelativeDate
import kotlinx.coroutines.launch

@Composable
fun SourcesScreen(
    feeds: List<FeedWithCounts>,
    categories: List<CategoryWithCount>,
    status: OperationStatus,
    onOpenAddFeed: () -> Unit,
    onImportStarterFeeds: () -> Unit,
    onSyncAll: () -> Unit,
    onSyncSingleFeed: (Long) -> Unit,
    onUpdateFeedCategory: (Long, Long?) -> Unit,
    onUpdateFeedAutoDownload: (Long, Boolean, Int) -> Unit,
    onToggleFeedEnabled: (Long, Boolean) -> Unit,
    onDeleteFeed: (Long) -> Unit,
    onAddCategory: (String) -> Unit,
    onRenameCategory: (CategoryEntity, String) -> Unit,
    onDeleteCategory: (Long) -> Unit,
    onImportOpml: (String) -> Unit,
    onExportOpml: suspend () -> String,
    onShowMessage: (String) -> Unit
) {
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showOpmlDialog by remember { mutableStateOf(false) }
    var feedPendingDelete by remember { mutableStateOf<FeedWithCounts?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("订阅与分类管理", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "共 ${feeds.size} 个自定义源 · ${categories.size} 个分类",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onSyncAll,
                enabled = !status.isSyncing,
                modifier = Modifier.testTag("sync_all_sources_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "同步全部")
            }
            IconButton(
                onClick = onOpenAddFeed,
                modifier = Modifier.testTag("sources_add_feed_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "新增订阅源")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = { showCategoryDialog = true },
                modifier = Modifier.weight(1f).testTag("manage_categories_button")
            ) {
                Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("管理分类")
            }
            OutlinedButton(
                onClick = { showOpmlDialog = true },
                modifier = Modifier.weight(1f).testTag("opml_dialog_button")
            ) {
                Icon(Icons.Filled.ImportExport, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("OPML 导入导出")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 8.dp))

        if (feeds.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("尚未订阅任何 RSS 或播客源", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "支持任意标准 RSS 2.0、Atom 1.0 及播客 XML 地址，也可导入 OPML 订阅列表。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onOpenAddFeed) { Text("添加订阅源") }
                        FilledTonalButton(onClick = onImportStarterFeeds) { Text("导入精选源") }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(feeds, key = { it.feed.id }) { item ->
                    SourceFeedCard(
                        item = item,
                        categories = categories,
                        onSyncNow = { onSyncSingleFeed(item.feed.id) },
                        onChangeCategory = { catId -> onUpdateFeedCategory(item.feed.id, catId) },
                        onUpdateAutoDownload = { enabled, maxKeep ->
                            onUpdateFeedAutoDownload(item.feed.id, enabled, maxKeep)
                        },
                        onToggleEnabled = { onToggleFeedEnabled(item.feed.id, it) },
                        onRequestDelete = { feedPendingDelete = item }
                    )
                }
            }
        }
    }

    if (showCategoryDialog) {
        CategoryManagerDialog(
            categories = categories,
            onDismiss = { showCategoryDialog = false },
            onAddCategory = onAddCategory,
            onRenameCategory = onRenameCategory,
            onDeleteCategory = onDeleteCategory
        )
    }

    if (showOpmlDialog) {
        OpmlDialog(
            onDismiss = { showOpmlDialog = false },
            onImportOpml = onImportOpml,
            onExportOpml = onExportOpml,
            onShowMessage = onShowMessage
        )
    }

    feedPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { feedPendingDelete = null },
            title = { Text("删除订阅源") },
            text = { Text("确定删除「${target.feed.title}」吗？该源下的离线文章与播客缓存也将一并清理。") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteFeed(target.feed.id)
                        feedPendingDelete = null
                    }
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { feedPendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SourceFeedCard(
    item: FeedWithCounts,
    categories: List<CategoryWithCount>,
    onSyncNow: () -> Unit,
    onChangeCategory: (Long?) -> Unit,
    onUpdateAutoDownload: (Boolean, Int) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRequestDelete: () -> Unit
) {
    val feed = item.feed
    var showCatMenu by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = feed.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = when (feed.feedType) {
                                    FeedType.PODCAST_VIDEO -> "视频播客"
                                    FeedType.PODCAST_AUDIO -> "音频播客"
                                    else -> "图文RSS"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = feed.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(checked = feed.isEnabled, onCheckedChange = onToggleEnabled)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showCatMenu = true }
                    ) {
                        Text(
                            text = "分类：${item.categoryName ?: "未分类"}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    DropdownMenu(expanded = showCatMenu, onDismissRequest = { showCatMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("未分类") },
                            onClick = {
                                onChangeCategory(null)
                                showCatMenu = false
                            }
                        )
                        categories.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.category.name) },
                                onClick = {
                                    onChangeCategory(cat.category.id)
                                    showCatMenu = false
                                }
                            )
                        }
                    }
                }

                Text(
                    text = "未读 ${item.unreadArticles} · 剧集 ${item.episodeCount} · 已缓存 ${item.downloadedEpisodes}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (feed.feedType != FeedType.ARTICLE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("自动下载最新剧集（上限 ${feed.maxKeepDownloads} 集）", style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                if (feed.maxKeepDownloads > 1) {
                                    onUpdateAutoDownload(feed.autoDownloadEnabled, feed.maxKeepDownloads - 1)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("-") }
                        TextButton(
                            onClick = {
                                if (feed.maxKeepDownloads < 10) {
                                    onUpdateAutoDownload(feed.autoDownloadEnabled, feed.maxKeepDownloads + 1)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) { Text("+") }
                        Switch(
                            checked = feed.autoDownloadEnabled,
                            onCheckedChange = { onUpdateAutoDownload(it, feed.maxKeepDownloads) }
                        )
                    }
                }
            }

            if (!feed.lastError.isNullOrBlank()) {
                Text(
                    text = "上次同步异常：${feed.lastError}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "同步于 ${formatRelativeDate(feed.lastSyncedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onSyncNow) { Text("立即拉取") }
                IconButton(onClick = onRequestDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "删除订阅源", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun CategoryManagerDialog(
    categories: List<CategoryWithCount>,
    onDismiss: () -> Unit,
    onAddCategory: (String) -> Unit,
    onRenameCategory: (CategoryEntity, String) -> Unit,
    onDeleteCategory: (Long) -> Unit
) {
    var newCategoryName by remember { mutableStateOf("") }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var editingName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("分类文件夹管理", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newCategoryName,
                        onValueChange = { newCategoryName = it },
                        placeholder = { Text("新建分类名称") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("new_category_input")
                    )
                    Button(
                        onClick = {
                            onAddCategory(newCategoryName)
                            newCategoryName = ""
                        },
                        enabled = newCategoryName.isNotBlank()
                    ) { Text("添加") }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                categories.forEach { catWithCount ->
                    val cat = catWithCount.category
                    if (editingCategory?.id == cat.id) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = editingName,
                                onValueChange = { editingName = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                onRenameCategory(cat, editingName)
                                editingCategory = null
                            }) { Text("保存") }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cat.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${catWithCount.feedCount} 个订阅源",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = {
                                editingCategory = cat
                                editingName = cat.name
                            }) { Text("重命名") }
                            IconButton(onClick = { onDeleteCategory(cat.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除分类", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun OpmlDialog(
    onDismiss: () -> Unit,
    onImportOpml: (String) -> Unit,
    onExportOpml: suspend () -> String,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var opmlText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OPML 订阅迁移", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "粘贴来自其他 RSS 阅读器的 OPML XML 内容即可批量导入，或导出当前全部订阅并复制到剪贴板。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = opmlText,
                    onValueChange = { opmlText = it },
                    placeholder = { Text("<opml version=\"2.0\">...</opml>") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val exported = onExportOpml()
                            opmlText = exported
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("FolioCast OPML", exported))
                            onShowMessage("已导出 OPML 并复制到剪贴板")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("导出当前订阅到文本框并复制")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onImportOpml(opmlText)
                    onDismiss()
                },
                enabled = opmlText.isNotBlank()
            ) { Text("导入 OPML") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
