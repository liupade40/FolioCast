package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.ThemeMode
import com.example.data.prefs.UserSettings
import com.example.data.repository.SupportedLanguage
import com.example.media.AsrModelSpec
import com.example.media.SubtitleGenerationState
import com.example.ui.OperationStatus

@Composable
fun SettingsScreen(
    settings: UserSettings,
    status: OperationStatus,
    subtitleGenState: SubtitleGenerationState,
    asrModels: List<AsrModelSpec>,
    supportedLanguages: List<SupportedLanguage>,
    onThemeModeChange: (ThemeMode) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onSyncIntervalChange: (Int) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onGlobalMaxEpisodesChange: (Int) -> Unit,
    onTargetLangChange: (String) -> Unit,
    onAutoTranslateSubtitlesChange: (Boolean) -> Unit,
    onDownloadLangModel: (String) -> Unit,
    onDeleteLangModel: (String) -> Unit,
    onDownloadAsrModel: (String) -> Unit,
    onDeleteAsrModel: (String) -> Unit,
    onClearMediaCache: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Text("偏好与离线引擎", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "管理纸感主题、WorkManager 同步策略、Media3 缓存与 ML Kit 离线模型",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SettingsCard(title = "阅读视觉与纸感主题") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ThemeMode.PAPER_LIGHT to "纸感日间",
                        ThemeMode.INK_DARK to "墨韵夜间",
                        ThemeMode.SYSTEM to "跟随系统"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("theme_chip_${mode.name}")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text("默认正文阅读字号：${settings.readerFontSizeSp.toInt()}sp", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.readerFontSizeSp,
                    onValueChange = onFontSizeChange,
                    valueRange = 14f..24f
                )
            }
        }

        item {
            SettingsCard(title = "后台静默同步与自动下载 (WorkManager & Media3)") {
                Text("后台拉取 RSS 更新频率", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 3, 6, 12, 24).forEach { hours ->
                        FilterChip(
                            selected = settings.syncIntervalHours == hours,
                            onClick = { onSyncIntervalChange(hours) },
                            label = { Text("每 ${hours}h") }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("仅在 Wi-Fi 下自动下载播客", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "开启后，后台同步仅在非计量 Wi-Fi 网络下触发离线缓存",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.wifiOnlyAutoDownload,
                        onCheckedChange = onWifiOnlyChange,
                        modifier = Modifier.testTag("wifi_only_switch")
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("单源默认保留最新集数", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "超出上限的已播剧集将自动清理以释放空间",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { if (settings.globalMaxEpisodesPerFeed > 1) onGlobalMaxEpisodesChange(settings.globalMaxEpisodesPerFeed - 1) },
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) { Text("-") }
                        Text(
                            "${settings.globalMaxEpisodesPerFeed} 集",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                        OutlinedButton(
                            onClick = { if (settings.globalMaxEpisodesPerFeed < 10) onGlobalMaxEpisodesChange(settings.globalMaxEpisodesPerFeed + 1) },
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) { Text("+") }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val mb = settings.let { status.cacheBytes / (1024f * 1024f) }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("播客离线缓存空间", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = String.format("当前已占用 %.1f MB", mb),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onClearMediaCache,
                        modifier = Modifier.testTag("clear_cache_button")
                    ) {
                        Text("清空缓存")
                    }
                }
            }
        }

        item {
            SettingsCard(title = "ML Kit 端侧离线翻译模型") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("加载字幕时自动离线翻译", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "关闭后可在阅读或播放页手动点击翻译",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.autoTranslateSubtitles,
                        onCheckedChange = onAutoTranslateSubtitlesChange
                    )
                }
                Text("目标翻译语种", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    supportedLanguages.forEach { lang ->
                        FilterChip(
                            selected = settings.targetTranslationLangCode == lang.code,
                            onClick = { onTargetLangChange(lang.code) },
                            label = { Text(lang.displayName) }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Text(
                    "离线语言包管理（下载后即可在无网环境下翻译文章与播客字幕）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                supportedLanguages.forEach { lang ->
                    val downloaded = status.downloadedLangCodes.contains(lang.code)
                    val isDownloading = status.downloadingLangCode == lang.code
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(lang.displayName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        if (isDownloading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else if (downloaded) {
                            Icon(
                                Icons.Filled.CloudDone,
                                contentDescription = "已下载",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("已离线", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            IconButton(onClick = { onDeleteLangModel(lang.code) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除语言包", modifier = Modifier.size(18.dp))
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onDownloadLangModel(lang.code) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("下载")
                            }
                        }
                    }
                }
            }
        }

        item {
            SettingsCard(title = "端侧音频字幕识别模型（无需录音权限）") {
                Text(
                    "直接解码本地 MP3/MP4 音轨生成带时间轴字幕，无需麦克风录音权限。推荐优先下载 SenseVoice 高精度多语种模型（自带标点与 VAD 断句）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                asrModels.forEach { spec ->
                    val installed = subtitleGenState.installedModelLangs.contains(spec.langCode)
                    val isDownloading = subtitleGenState.downloadingModelLang == spec.langCode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(spec.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${spec.sizeLabel} · ${spec.subtitle}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isDownloading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "${(subtitleGenState.modelDownloadProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall
                            )
                        } else if (installed) {
                            Icon(
                                Icons.Filled.CloudDone,
                                contentDescription = "已下载",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("已离线", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            IconButton(onClick = { onDeleteAsrModel(spec.langCode) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除识别模型", modifier = Modifier.size(18.dp))
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onDownloadAsrModel(spec.langCode) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("下载")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}
