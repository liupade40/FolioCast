package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.local.ArticleWithFeed
import com.example.data.prefs.UserSettings
import com.example.ui.components.OfflineBadge
import com.example.ui.components.formatRelativeDate

@Composable
fun ArticleReaderScreen(
    article: ArticleWithFeed?,
    settings: UserSettings,
    isTranslating: Boolean,
    onBack: () -> Unit,
    onMarkRead: (Boolean) -> Unit,
    onToggleStar: () -> Unit,
    onTranslate: () -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit
) {
    LaunchedEffect(article?.article?.id) {
        if (article != null && !article.article.isRead) {
            onMarkRead(true)
        }
    }

    if (article == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    ArticleReaderContent(
        article = article,
        settings = settings,
        isTranslating = isTranslating,
        onBack = onBack,
        onToggleRead = { onMarkRead(!article.article.isRead) },
        onToggleStar = onToggleStar,
        onTranslate = onTranslate,
        onFontSizeChange = onFontSizeChange,
        onLineHeightChange = onLineHeightChange
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleReaderContent(
    article: ArticleWithFeed,
    settings: UserSettings,
    isTranslating: Boolean,
    onBack: (() -> Unit)?,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    onTranslate: () -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit
) {
    val context = LocalContext.current
    val item = article.article
    var showTypographyMenu by remember { mutableStateOf(false) }
    var showBilingual by remember(item.id) { mutableStateOf(!item.translatedText.isNullOrBlank()) }

    LaunchedEffect(item.translatedText) {
        if (!item.translatedText.isNullOrBlank()) showBilingual = true
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            navigationIcon = {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("reader_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            },
            title = {
                Text(
                    text = article.feedTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1
                )
            },
            actions = {
                Box {
                    IconButton(
                        onClick = { showTypographyMenu = true },
                        modifier = Modifier.testTag("reader_typography_button")
                    ) {
                        Icon(Icons.Filled.TextFields, contentDescription = "排版设置")
                    }
                    DropdownMenu(
                        expanded = showTypographyMenu,
                        onDismissRequest = { showTypographyMenu = false }
                    ) {
                        Column(
                            modifier = Modifier
                                .width(240.dp)
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("字号 ${settings.readerFontSizeSp.toInt()}sp", style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = settings.readerFontSizeSp,
                                onValueChange = onFontSizeChange,
                                valueRange = 14f..24f
                            )
                            Text(
                                "行距 ${String.format("%.2f", settings.readerLineHeightMultiplier)}x",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Slider(
                                value = settings.readerLineHeightMultiplier,
                                onValueChange = onLineHeightChange,
                                valueRange = 1.4f..2.0f
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onToggleRead,
                    modifier = Modifier.testTag("reader_toggle_read_button")
                ) {
                    Icon(
                        imageVector = if (item.isRead) Icons.Filled.MarkEmailUnread else Icons.Filled.MarkEmailRead,
                        contentDescription = if (item.isRead) "标为未读" else "标为已读"
                    )
                }
                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier.testTag("reader_star_button")
                ) {
                    Icon(
                        imageVector = if (item.isStarred) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = "收藏",
                        tint = if (item.isStarred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                if (item.link.isNotBlank()) {
                    IconButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link)))
                            }
                        }
                    ) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = "浏览器打开原文")
                    }
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 660.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OfflineBadge("本地正文已缓存")
                    if (!article.categoryName.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = article.categoryName,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${item.readingMinutes} 分钟阅读",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp, lineHeight = 35.sp)
                )

                if (!item.translatedTitle.isNullOrBlank() && showBilingual) {
                    Text(
                        text = item.translatedTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Text(
                    text = buildString {
                        if (item.author.isNotBlank()) append("${item.author} · ")
                        append(formatRelativeDate(item.publishedAt))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // On-device translation bar
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (item.translatedText.isNullOrBlank()) {
                                onTranslate()
                            } else {
                                showBilingual = !showBilingual
                            }
                        },
                        enabled = !isTranslating,
                        modifier = Modifier.testTag("translate_article_button")
                    ) {
                        if (isTranslating) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("端侧翻译中…")
                        } else {
                            Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                when {
                                    item.translatedText.isNullOrBlank() -> "ML Kit 端侧离线翻译"
                                    showBilingual -> "隐藏译文对照"
                                    else -> "显示双语译文"
                                }
                            )
                        }
                    }
                }

                if (!item.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.imageUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = settings.readerFontSizeSp.sp,
                    lineHeight = (settings.readerFontSizeSp * settings.readerLineHeightMultiplier).sp
                )

                val originalParagraphs = remember(item.plainText) {
                    item.plainText.split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
                }
                val translatedParagraphs = remember(item.translatedText) {
                    item.translatedText.orEmpty().split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
                }

                if (originalParagraphs.isEmpty()) {
                    Text(
                        text = item.summary.ifBlank { "该订阅源未在 XML 中提供完整正文内容。" },
                        style = bodyStyle
                    )
                } else {
                    originalParagraphs.forEachIndexed { idx, para ->
                        Text(text = para, style = bodyStyle)
                        val translatedPara = translatedParagraphs.getOrNull(idx)
                        if (showBilingual && !translatedPara.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = translatedPara,
                                    style = bodyStyle.copy(
                                        fontSize = (settings.readerFontSizeSp - 1f).sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(48.dp))
            }
        }
    }
}
