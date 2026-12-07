package com.example.data.network

import com.example.data.local.FeedType

data class StarterFeedPreset(
    val title: String,
    val url: String,
    val description: String,
    val categoryName: String,
    val feedType: String
)

object StarterFeeds {
    val presets = listOf(
        StarterFeedPreset(
            title = "少数派 sspai",
            url = "https://sspai.com/feed",
            description = "高效工作与数字生活深度长文",
            categoryName = "科技与工程",
            feedType = FeedType.ARTICLE
        ),
        StarterFeedPreset(
            title = "机核 GCORES",
            url = "https://www.gcores.com/rss",
            description = "游戏文化与深度电台播客节目",
            categoryName = "人文社论",
            feedType = FeedType.PODCAST_AUDIO
        ),
        StarterFeedPreset(
            title = "Podcasting 2.0",
            url = "https://mp3s.nashownotes.com/pc20rss.xml",
            description = "支持内嵌 SRT/VTT 字幕的英文播客源",
            categoryName = "外语播客",
            feedType = FeedType.PODCAST_AUDIO
        ),
        StarterFeedPreset(
            title = "NPR Planet Money",
            url = "https://feeds.npr.org/510289/podcast.xml",
            description = "英文经济故事与趣味短篇播客",
            categoryName = "外语播客",
            feedType = FeedType.PODCAST_AUDIO
        ),
        StarterFeedPreset(
            title = "Android Developers Blog",
            url = "https://android-developers.googleblog.com/feeds/posts/default?alt=rss",
            description = "Android 官方工程技术博客与发布动态",
            categoryName = "科技与工程",
            feedType = FeedType.ARTICLE
        )
    )
}
