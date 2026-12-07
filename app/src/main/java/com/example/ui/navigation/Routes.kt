package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object TodayRoute

@Serializable
data object PodcastsRoute

@Serializable
data object SourcesRoute

@Serializable
data object SettingsRoute

@Serializable
data class ArticleReaderRoute(val articleId: Long)

@Serializable
data class PlayerDetailRoute(val episodeId: Long)
