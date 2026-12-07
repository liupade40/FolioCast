package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object FeedType {
    const val ARTICLE = "ARTICLE"
    const val PODCAST_AUDIO = "PODCAST_AUDIO"
    const val PODCAST_VIDEO = "PODCAST_VIDEO"
}

object DownloadState {
    const val NONE = 0
    const val QUEUED = 1
    const val DOWNLOADING = 2
    const val COMPLETED = 3
    const val FAILED = 4
}

object SubtitleSource {
    const val RSS_TRANSCRIPT = "RSS_TRANSCRIPT"
    const val EMBEDDED_TRACK = "EMBEDDED_TRACK"
    const val ON_DEVICE_ASR = "ON_DEVICE_ASR"
}

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    val colorHex: Long = 0xFFB44C28,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "feeds",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["url"], unique = true),
        Index(value = ["categoryId"])
    ]
)
data class FeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val description: String = "",
    val siteUrl: String = "",
    val imageUrl: String? = null,
    val feedType: String = FeedType.ARTICLE,
    val categoryId: Long? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val autoDownloadEnabled: Boolean = true,
    val maxKeepDownloads: Int = 3,
    val isEnabled: Boolean = true,
    val lastSyncedAt: Long = 0L,
    val lastError: String? = null
)

@Entity(
    tableName = "articles",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["feedId", "guid"], unique = true),
        Index(value = ["publishedAt"])
    ]
)
data class ArticleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedId: Long,
    val guid: String,
    val title: String,
    val author: String = "",
    val link: String = "",
    val summary: String = "",
    val contentHtml: String = "",
    val plainText: String = "",
    val translatedTitle: String? = null,
    val translatedText: String? = null,
    val imageUrl: String? = null,
    val publishedAt: Long = System.currentTimeMillis(),
    val readingMinutes: Int = 3,
    val isRead: Boolean = false,
    val isStarred: Boolean = false,
    val fetchedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "episodes",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["feedId", "guid"], unique = true),
        Index(value = ["publishedAt"]),
        Index(value = ["downloadState"])
    ]
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedId: Long,
    val guid: String,
    val title: String,
    val description: String = "",
    val mediaUrl: String,
    val mimeType: String = "audio/mpeg",
    val isVideo: Boolean = false,
    val imageUrl: String? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val publishedAt: Long = System.currentTimeMillis(),
    val isPlayed: Boolean = false,
    val isStarred: Boolean = false,
    val downloadState: Int = DownloadState.NONE,
    val downloadProgress: Float = 0f,
    val transcriptUrl: String? = null,
    val transcriptType: String? = null,
    val localTranscriptLoaded: Boolean = false
)

@Entity(
    tableName = "subtitle_cues",
    foreignKeys = [
        ForeignKey(
            entity = EpisodeEntity::class,
            parentColumns = ["id"],
            childColumns = ["episodeId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["episodeId", "startMs"])
    ]
)
data class SubtitleCueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val episodeId: Long,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String? = null,
    val sourceType: String = SubtitleSource.RSS_TRANSCRIPT
)

data class ArticleWithFeed(
    @Embedded val article: ArticleEntity,
    val feedTitle: String,
    val feedImageUrl: String?,
    val categoryId: Long?,
    val categoryName: String?
)

data class EpisodeWithFeed(
    @Embedded val episode: EpisodeEntity,
    val feedTitle: String,
    val feedImageUrl: String?,
    val categoryId: Long?,
    val categoryName: String?
)

data class FeedWithCounts(
    @Embedded val feed: FeedEntity,
    val categoryName: String?,
    val unreadArticles: Int,
    val episodeCount: Int,
    val downloadedEpisodes: Int
)

data class CategoryWithCount(
    @Embedded val category: CategoryEntity,
    val feedCount: Int,
    val unreadCount: Int
)
