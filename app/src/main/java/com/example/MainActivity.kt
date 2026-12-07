package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.local.DownloadState
import com.example.ui.FolioCastViewModel
import com.example.ui.components.AddFeedDialog
import com.example.ui.components.MiniPlayerBar
import com.example.ui.navigation.ArticleReaderRoute
import com.example.ui.navigation.PlayerDetailRoute
import com.example.ui.navigation.PodcastsRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.SourcesRoute
import com.example.ui.navigation.TodayRoute
import com.example.ui.screens.ArticleReaderScreen
import com.example.ui.screens.PodcastPlayerScreen
import com.example.ui.screens.PodcastsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SourcesScreen
import com.example.ui.screens.TodayArticlesScreen
import com.example.ui.theme.FolioCastTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FolioCastRoot()
        }
    }
}

private data class TopLevelNavItem(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun FolioCastRoot(viewModel: FolioCastViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val articles by viewModel.articles.collectAsStateWithLifecycle()
    val episodes by viewModel.episodes.collectAsStateWithLifecycle()
    val downloadQueue by viewModel.downloadQueue.collectAsStateWithLifecycle()
    val articleFilter by viewModel.articleFilter.collectAsStateWithLifecycle()
    val podcastFilter by viewModel.podcastFilter.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val subtitleGenState by viewModel.subtitleGenState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showAddFeedDialog by remember { mutableStateOf(false) }

    // Request POST_NOTIFICATIONS on Android 13+ for download/playback notification controls
    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    FolioCastTheme(themeMode = settings.themeMode) {
        val navController = rememberNavController()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination

        val isTopLevelDestination = currentDestination?.let { dest ->
            dest.hasRoute<TodayRoute>() ||
                dest.hasRoute<PodcastsRoute>() ||
                dest.hasRoute<SourcesRoute>() ||
                dest.hasRoute<SettingsRoute>()
        } ?: true

        val navItems = remember {
            listOf(
                TopLevelNavItem(TodayRoute, "阅读", Icons.Filled.MenuBook, Icons.Outlined.MenuBook, "nav_today"),
                TopLevelNavItem(PodcastsRoute, "播客", Icons.Filled.Headphones, Icons.Outlined.Headphones, "nav_podcasts"),
                TopLevelNavItem(SourcesRoute, "订阅", Icons.Filled.RssFeed, Icons.Outlined.RssFeed, "nav_sources"),
                TopLevelNavItem(SettingsRoute, "设置", Icons.Filled.Tune, Icons.Outlined.Tune, "nav_settings")
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (isTopLevelDestination && !useNavRail) {
                        Column(modifier = Modifier.navigationBarsPadding()) {
                            if (playbackState.currentEpisodeId != null) {
                                MiniPlayerBar(
                                    playbackState = playbackState,
                                    onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                    onForward30s = { viewModel.playbackController.seekBy(30_000L) },
                                    onOpenPlayer = { epId ->
                                        navController.navigate(PlayerDetailRoute(epId))
                                    }
                                )
                            }
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = WindowInsets(0)
                            ) {
                                navItems.forEach { item ->
                                    val selected = when (item.route) {
                                        is TodayRoute -> currentDestination?.hasRoute<TodayRoute>() == true
                                        is PodcastsRoute -> currentDestination?.hasRoute<PodcastsRoute>() == true
                                        is SourcesRoute -> currentDestination?.hasRoute<SourcesRoute>() == true
                                        is SettingsRoute -> currentDestination?.hasRoute<SettingsRoute>() == true
                                        else -> false
                                    }
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(item.route) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        },
                                        label = { Text(item.label) },
                                        modifier = Modifier.testTag(item.testTag)
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isTopLevelDestination && useNavRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            navItems.forEach { item ->
                                val selected = when (item.route) {
                                    is TodayRoute -> currentDestination?.hasRoute<TodayRoute>() == true
                                    is PodcastsRoute -> currentDestination?.hasRoute<PodcastsRoute>() == true
                                    is SourcesRoute -> currentDestination?.hasRoute<SourcesRoute>() == true
                                    is SettingsRoute -> currentDestination?.hasRoute<SettingsRoute>() == true
                                    else -> false
                                }
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(item.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(item.label) },
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Box(modifier = Modifier.weight(1f)) {
                            NavHost(
                                navController = navController,
                                startDestination = TodayRoute
                            ) {
                                composable<TodayRoute> {
                                    TodayArticlesScreen(
                                        articles = articles,
                                        categories = categories,
                                        filter = articleFilter,
                                        status = status,
                                        settings = settings,
                                        hasAnyFeeds = feeds.isNotEmpty(),
                                        onSelectCategory = viewModel::updateArticleCategoryFilter,
                                        onToggleUnread = viewModel::toggleOnlyUnread,
                                        onToggleStarred = viewModel::toggleOnlyStarredArticles,
                                        onSearchChange = viewModel::updateArticleSearch,
                                        onSyncAll = viewModel::syncAllFeeds,
                                        onMarkAllRead = viewModel::markAllArticlesRead,
                                        onOpenAddFeed = { showAddFeedDialog = true },
                                        onImportStarterFeeds = viewModel::importStarterFeeds,
                                        onArticleClick = { item ->
                                            navController.navigate(ArticleReaderRoute(item.article.id))
                                        },
                                        onToggleArticleStar = { item ->
                                            viewModel.toggleArticleStarred(item.article.id, item.article.isStarred)
                                        },
                                        onToggleArticleRead = { item ->
                                            viewModel.markArticleRead(item.article.id, !item.article.isRead)
                                        },
                                        onTranslateArticle = viewModel::translateArticle,
                                        onFontSizeChange = viewModel::setReaderFontSize,
                                        onLineHeightChange = viewModel::setReaderLineHeight
                                    )
                                }

                                composable<PodcastsRoute> {
                                    PodcastsScreen(
                                        episodes = episodes,
                                        downloadQueue = downloadQueue,
                                        categories = categories,
                                        filter = podcastFilter,
                                        playbackState = playbackState,
                                        status = status,
                                        wifiOnlyAutoDownload = settings.wifiOnlyAutoDownload,
                                        onSelectCategory = viewModel::updatePodcastCategoryFilter,
                                        onToggleDownloadedOnly = viewModel::toggleOnlyDownloadedPodcasts,
                                        onToggleStarredOnly = viewModel::toggleOnlyStarredPodcasts,
                                        onSearchChange = viewModel::updatePodcastSearch,
                                        onSyncAll = viewModel::syncAllFeeds,
                                        onOpenAddFeed = { showAddFeedDialog = true },
                                        onImportStarterFeeds = viewModel::importStarterFeeds,
                                        onPlayOrToggleEpisode = { item ->
                                            if (playbackState.currentEpisodeId == item.episode.id) {
                                                viewModel.playbackController.togglePlayPause()
                                            } else {
                                                viewModel.playEpisode(item)
                                            }
                                        },
                                        onOpenEpisodePlayer = { epId ->
                                            navController.navigate(PlayerDetailRoute(epId))
                                        },
                                        onToggleDownload = viewModel::toggleEpisodeDownload,
                                        onToggleStar = { item ->
                                            viewModel.toggleEpisodeStarred(item.episode.id, item.episode.isStarred)
                                        }
                                    )
                                }

                                composable<SourcesRoute> {
                                    SourcesScreen(
                                        feeds = feeds,
                                        categories = categories,
                                        status = status,
                                        onOpenAddFeed = { showAddFeedDialog = true },
                                        onImportStarterFeeds = viewModel::importStarterFeeds,
                                        onSyncAll = viewModel::syncAllFeeds,
                                        onSyncSingleFeed = viewModel::syncSingleFeed,
                                        onUpdateFeedCategory = viewModel::updateFeedCategory,
                                        onUpdateFeedAutoDownload = viewModel::updateFeedAutoDownload,
                                        onToggleFeedEnabled = viewModel::setFeedEnabled,
                                        onDeleteFeed = viewModel::deleteFeed,
                                        onAddCategory = viewModel::addCategory,
                                        onRenameCategory = viewModel::renameCategory,
                                        onDeleteCategory = viewModel::deleteCategory,
                                        onImportOpml = viewModel::importOpmlContent,
                                        onExportOpml = viewModel::exportOpmlContent,
                                        onShowMessage = viewModel::emitMessage
                                    )
                                }

                                composable<SettingsRoute> {
                                    SettingsScreen(
                                        settings = settings,
                                        status = status,
                                        subtitleGenState = subtitleGenState,
                                        asrModels = viewModel.asrModels,
                                        supportedLanguages = viewModel.supportedLanguages,
                                        onThemeModeChange = viewModel::setThemeMode,
                                        onFontSizeChange = viewModel::setReaderFontSize,
                                        onSyncIntervalChange = viewModel::setSyncIntervalHours,
                                        onWifiOnlyChange = viewModel::setWifiOnlyAutoDownload,
                                        onGlobalMaxEpisodesChange = viewModel::setGlobalMaxEpisodesPerFeed,
                                        onTargetLangChange = viewModel::setTargetTranslationLangCode,
                                        onAutoTranslateSubtitlesChange = viewModel::setAutoTranslateSubtitles,
                                        onDownloadLangModel = viewModel::downloadLanguageModel,
                                        onDeleteLangModel = viewModel::deleteLanguageModel,
                                        onDownloadAsrModel = viewModel::downloadAsrModel,
                                        onDeleteAsrModel = viewModel::deleteAsrModel,
                                        onClearMediaCache = viewModel::clearAllMediaCache
                                    )
                                }

                                composable<ArticleReaderRoute> { backStackEntry ->
                                    val route = backStackEntry.toRoute<ArticleReaderRoute>()
                                    val article by viewModel.observeArticle(route.articleId)
                                        .collectAsStateWithLifecycle(initialValue = null)
                                    ArticleReaderScreen(
                                        article = article,
                                        settings = settings,
                                        isTranslating = status.isTranslatingArticle,
                                        onBack = { navController.popBackStack() },
                                        onMarkRead = { read -> viewModel.markArticleRead(route.articleId, read) },
                                        onToggleStar = {
                                            article?.let {
                                                viewModel.toggleArticleStarred(it.article.id, it.article.isStarred)
                                            }
                                        },
                                        onTranslate = {
                                            article?.let { viewModel.translateArticle(it) }
                                        },
                                        onFontSizeChange = viewModel::setReaderFontSize,
                                        onLineHeightChange = viewModel::setReaderLineHeight
                                    )
                                }

                                composable<PlayerDetailRoute> { backStackEntry ->
                                    val route = backStackEntry.toRoute<PlayerDetailRoute>()
                                    val episode by viewModel.observeEpisode(route.episodeId)
                                        .collectAsStateWithLifecycle(initialValue = null)
                                    val cues by viewModel.observeSubtitleCues(route.episodeId)
                                        .collectAsStateWithLifecycle(initialValue = emptyList())
                                    PodcastPlayerScreen(
                                        episode = episode,
                                        cues = cues,
                                        playbackState = playbackState,
                                        subtitleGenState = subtitleGenState,
                                        asrModels = viewModel.asrModels,
                                        status = status,
                                        player = viewModel.playbackController.getPlayer(),
                                        onBack = { navController.popBackStack() },
                                        onPlayEpisode = viewModel::playEpisode,
                                        onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                        onSeekTo = { pos -> viewModel.playbackController.seekTo(pos) },
                                        onSeekBy = { delta -> viewModel.playbackController.seekBy(delta) },
                                        onSpeedChange = { spd -> viewModel.playbackController.setPlaybackSpeed(spd) },
                                        onSleepTimerChange = { mins -> viewModel.playbackController.setSleepTimer(mins) },
                                        onToggleDownload = viewModel::toggleEpisodeDownload,
                                        onToggleStar = { item ->
                                            viewModel.toggleEpisodeStarred(item.episode.id, item.episode.isStarred)
                                        },
                                        onLoadRssTranscript = { epId -> viewModel.loadRssTranscript(epId) },
                                        onTranslateSubtitles = viewModel::translateEpisodeSubtitles,
                                        onGenerateSubtitlesFromAudio = viewModel::generateLocalSubtitlesFromAudio,
                                        onCancelSubtitleGeneration = viewModel::cancelSubtitleGeneration
                                    )
                                }
                            }
                        }

                        if (isTopLevelDestination && useNavRail && playbackState.currentEpisodeId != null) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                onForward30s = { viewModel.playbackController.seekBy(30_000L) },
                                onOpenPlayer = { epId ->
                                    navController.navigate(PlayerDetailRoute(epId))
                                }
                            )
                        }
                    }
                }
            }
        }

        if (showAddFeedDialog) {
            AddFeedDialog(
                categories = categories,
                isAdding = status.isAddingFeed,
                defaultMaxKeep = settings.globalMaxEpisodesPerFeed,
                onDismiss = { showAddFeedDialog = false },
                onConfirm = { url, catId, autoDownload, maxKeep ->
                    viewModel.addCustomFeed(url, catId, autoDownload, maxKeep) { success ->
                        if (success) showAddFeedDialog = false
                    }
                }
            )
        }
    }
}
