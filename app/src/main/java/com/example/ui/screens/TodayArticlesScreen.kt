package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ArticleWithFeed
import com.example.data.local.CategoryWithCount
import com.example.data.prefs.UserSettings
import com.example.ui.ArticleFilterState
import com.example.ui.OperationStatus
import com.example.ui.components.CategoryFilterStrip
import com.example.ui.components.OfflineBadge
import com.example.ui.components.formatRelativeDate

@Composable
fun TodayArticlesScreen(
    articles: List<ArticleWithFeed>,
    categories: List<CategoryWithCount>,
    filter: ArticleFilterState,
    status: OperationStatus,
    settings: UserSettings,
    hasAnyFeeds: Boolean,
    onSelectCategory: (Long?) -> Unit,
    onToggleUnread: () -> Unit,
    onToggleStarred: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSyncAll: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenAddFeed: () -> Unit,
    onImportStarterFeeds: () -> Unit,
    onArticleClick: (ArticleWithFeed) -> Unit,
    onToggleArticleStar: (ArticleWithFeed) -> Unit,
    onToggleArticleRead: (ArticleWithFeed) -> Unit,
    onTranslateArticle: (ArticleWithFeed) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit
) {
    var showSearch by remember { mutableStateOf(false) }
    var selectedTabletArticleId by remember { mutableStateOf<Long?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp
        val selectedArticle = if (isExpanded) {
            articles.firstOrNull { it.article.id == selectedTabletArticleId } ?: articles.firstOrNull()
        } else null

        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = if (isExpanded) {
                    Modifier.width(400.dp).fillMaxHeight()
                } else {
                    Modifier.fillMaxSize()
                }
            ) {
                // Masthead
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "纸阅声",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (settings.lastSyncTimeMs > 0L) {
                                "离线书桌 · 上次同步 ${formatRelativeDate(settings.lastSyncTimeMs)}"
                            } else {
                                "离线书桌 · 本地 Room 缓存就绪"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showSearch = !showSearch },
                        modifier = Modifier.testTag("search_articles_button")
                    ) {
                        Icon(
                            imageVector = if (showSearch) Icons.Outlined.Close else Icons.Filled.Search,
                            contentDescription = "搜索文章"
                        )
                    }
                    IconButton(
                        onClick = onMarkAllRead,
                        modifier = Modifier.testTag("mark_all_read_button")
                    ) {
                        Icon(Icons.Filled.DoneAll, contentDescription = "全部标为已读")
                    }
                    IconButton(
                        onClick = onSyncAll,
                        enabled = !status.isSyncing,
                        modifier = Modifier.testTag("sync_feeds_button")
                    ) {
                        if (status.isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "立即同步")
                        }
                    }
                    IconButton(
                        onClick = onOpenAddFeed,
                        modifier = Modifier.testTag("add_feed_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "添加订阅源")
                    }
                }

                AnimatedVisibility(visible = showSearch) {
                    OutlinedTextField(
                        value = filter.query,
                        onValueChange = onSearchChange,
                        placeholder = { Text("搜索离线文章标题、正文或订阅源…") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("article_search_input")
                    )
                }

                CategoryFilterStrip(
                    categories = categories,
                    selectedCategoryId = filter.categoryId,
                    onSelectCategory = onSelectCategory
                )

                // Secondary filter row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = filter.onlyUnread,
                        onClick = onToggleUnread,
                        label = { Text("仅看未读") },
                        modifier = Modifier.testTag("filter_unread_chip")
                    )
                    FilterChip(
                        selected = filter.onlyStarred,
                        onClick = onToggleStarred,
                        label = { Text("已收藏") },
                        modifier = Modifier.testTag("filter_starred_chip")
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${articles.size} 篇",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 4.dp)
                )

                if (articles.isEmpty()) {
                    EmptyArticlesState(
                        hasAnyFeeds = hasAnyFeeds,
                        isSyncing = status.isSyncing,
                        onOpenAddFeed = onOpenAddFeed,
                        onImportStarterFeeds = onImportStarterFeeds,
                        onSyncAll = onSyncAll
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(articles, key = { it.article.id }) { item ->
                            ArticleEditorialCard(
                                item = item,
                                isSelected = isExpanded && selectedArticle?.article?.id == item.article.id,
                                onClick = {
                                    if (isExpanded) {
                                        selectedTabletArticleId = item.article.id
                                        if (!item.article.isRead) onToggleArticleRead(item)
                                    } else {
                                        onArticleClick(item)
                                    }
                                },
                                onToggleStar = { onToggleArticleStar(item) }
                            )
                        }
                    }
                }
            }

            if (isExpanded) {
                VerticalDivider(color = MaterialTheme.colorScheme.outline)
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (selectedArticle != null) {
                        ArticleReaderContent(
                            article = selectedArticle,
                            settings = settings,
                            isTranslating = status.isTranslatingArticle,
                            onBack = null,
                            onToggleRead = { onToggleArticleRead(selectedArticle) },
                            onToggleStar = { onToggleArticleStar(selectedArticle) },
                            onTranslate = { onTranslateArticle(selectedArticle) },
                            onFontSizeChange = onFontSizeChange,
                            onLineHeightChange = onLineHeightChange
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Outlined.Article,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    "从左侧选择一篇文章开始阅读",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleEditorialCard(
    item: ArticleWithFeed,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleStar: () -> Unit
) {
    val article = item.article
    val readAlpha = if (article.isRead) 0.72f else 1f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("article_card_${article.id}"),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .alpha(readAlpha),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!article.isRead) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                }
                Text(
                    text = item.feedTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!item.categoryName.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = item.categoryName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "${article.readingMinutes} 分钟",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = article.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = if (article.isRead) FontWeight.Normal else FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (article.summary.isNotBlank()) {
                        Text(
                            text = article.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!article.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = article.imageUrl,
                        contentDescription = article.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OfflineBadge("离线已存")
                if (!article.translatedText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "双语译文",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = formatRelativeDate(article.publishedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (article.isStarred) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = if (article.isStarred) "取消收藏" else "收藏文章",
                        tint = if (article.isStarred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyArticlesState(
    hasAnyFeeds: Boolean,
    isSyncing: Boolean,
    onOpenAddFeed: () -> Unit,
    onImportStarterFeeds: () -> Unit,
    onSyncAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.img_empty_reader),
            contentDescription = "纸感书桌插画",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .height(190.dp)
                .clip(RoundedCornerShape(20.dp))
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = if (hasAnyFeeds) "当前筛选条件下暂无文章" else "把你喜欢的博客与播客装进口袋",
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (hasAnyFeeds) {
                "尝试切换分类筛选，或点击同步获取最新内容。"
            } else {
                "添加任意标准 RSS/Atom/Podcast 订阅源，文章正文与最新播客将自动缓存本地，断网也能从容阅读收听。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (!hasAnyFeeds) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onOpenAddFeed,
                    modifier = Modifier.testTag("empty_add_feed_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("添加自定义源")
                }
                FilledTonalButton(
                    onClick = onImportStarterFeeds,
                    enabled = !isSyncing,
                    modifier = Modifier.testTag("empty_import_starter_button")
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("导入精选示例源")
                }
            }
        } else {
            FilledTonalButton(onClick = onSyncAll, enabled = !isSyncing) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("同步全部订阅")
            }
        }
    }
}
