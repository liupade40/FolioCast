package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query(
        """
        SELECT c.*,
            (SELECT COUNT(*) FROM feeds f WHERE f.categoryId = c.id) AS feedCount,
            (SELECT COUNT(*) FROM articles a INNER JOIN feeds f ON a.feedId = f.id WHERE f.categoryId = c.id AND a.isRead = 0) AS unreadCount
        FROM categories c
        ORDER BY c.sortOrder ASC, c.id ASC
        """
    )
    fun observeCategoriesWithCounts(): Flow<List<CategoryWithCount>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC, id ASC")
    suspend fun getAllOnce(): List<CategoryEntity>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(category: CategoryEntity): Long

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface FeedDao {
    @Query(
        """
        SELECT f.*,
            c.name AS categoryName,
            (SELECT COUNT(*) FROM articles a WHERE a.feedId = f.id AND a.isRead = 0) AS unreadArticles,
            (SELECT COUNT(*) FROM episodes e WHERE e.feedId = f.id) AS episodeCount,
            (SELECT COUNT(*) FROM episodes e WHERE e.feedId = f.id AND e.downloadState = 3) AS downloadedEpisodes
        FROM feeds f
        LEFT JOIN categories c ON f.categoryId = c.id
        ORDER BY f.title COLLATE NOCASE ASC
        """
    )
    fun observeFeedsWithCounts(): Flow<List<FeedWithCounts>>

    @Query("SELECT * FROM feeds WHERE isEnabled = 1")
    suspend fun getEnabledFeedsOnce(): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun getById(id: Long): FeedEntity?

    @Query("SELECT * FROM feeds WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): FeedEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(feed: FeedEntity): Long

    @Update
    suspend fun update(feed: FeedEntity)

    @Query("UPDATE feeds SET categoryId = :categoryId WHERE id = :feedId")
    suspend fun updateCategory(feedId: Long, categoryId: Long?)

    @Query("UPDATE feeds SET autoDownloadEnabled = :enabled, maxKeepDownloads = :maxKeep WHERE id = :feedId")
    suspend fun updatePodcastDownloadConfig(feedId: Long, enabled: Boolean, maxKeep: Int)

    @Query("UPDATE feeds SET isEnabled = :enabled WHERE id = :feedId")
    suspend fun setEnabled(feedId: Long, enabled: Boolean)

    @Query("UPDATE feeds SET lastSyncedAt = :timestamp, lastError = :error, etag = :etag, lastModified = :lastModified WHERE id = :feedId")
    suspend fun updateSyncMetadata(
        feedId: Long,
        timestamp: Long,
        error: String?,
        etag: String?,
        lastModified: String?
    )

    @Query("DELETE FROM feeds WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ArticleDao {
    @Query(
        """
        SELECT a.*, f.title AS feedTitle, f.imageUrl AS feedImageUrl, f.categoryId AS categoryId, c.name AS categoryName
        FROM articles a
        INNER JOIN feeds f ON a.feedId = f.id
        LEFT JOIN categories c ON f.categoryId = c.id
        WHERE (:categoryId IS NULL OR f.categoryId = :categoryId)
          AND (:feedId IS NULL OR a.feedId = :feedId)
          AND (:onlyUnread = 0 OR a.isRead = 0)
          AND (:onlyStarred = 0 OR a.isStarred = 1)
          AND (:query = '' OR a.title LIKE '%' || :query || '%' OR a.plainText LIKE '%' || :query || '%' OR f.title LIKE '%' || :query || '%')
        ORDER BY a.publishedAt DESC
        """
    )
    fun observeFilteredArticles(
        categoryId: Long?,
        feedId: Long?,
        onlyUnread: Boolean,
        onlyStarred: Boolean,
        query: String
    ): Flow<List<ArticleWithFeed>>

    @Query(
        """
        SELECT a.*, f.title AS feedTitle, f.imageUrl AS feedImageUrl, f.categoryId AS categoryId, c.name AS categoryName
        FROM articles a
        INNER JOIN feeds f ON a.feedId = f.id
        LEFT JOIN categories c ON f.categoryId = c.id
        WHERE a.id = :articleId
        """
    )
    fun observeArticleById(articleId: Long): Flow<ArticleWithFeed?>

    @Query("SELECT * FROM articles WHERE feedId = :feedId AND guid = :guid LIMIT 1")
    suspend fun getByFeedAndGuid(feedId: Long, guid: String): ArticleEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(article: ArticleEntity): Long

    @Query(
        """
        UPDATE articles
        SET title = :title, author = :author, link = :link, summary = :summary,
            contentHtml = :contentHtml, plainText = :plainText, imageUrl = :imageUrl,
            publishedAt = :publishedAt, readingMinutes = :readingMinutes, fetchedAt = :fetchedAt
        WHERE feedId = :feedId AND guid = :guid
        """
    )
    suspend fun refreshArticleContent(
        feedId: Long,
        guid: String,
        title: String,
        author: String,
        link: String,
        summary: String,
        contentHtml: String,
        plainText: String,
        imageUrl: String?,
        publishedAt: Long,
        readingMinutes: Int,
        fetchedAt: Long
    )

    @Transaction
    suspend fun upsertPreservingState(articles: List<ArticleEntity>) {
        for (article in articles) {
            val rowId = insertIgnore(article)
            if (rowId == -1L) {
                refreshArticleContent(
                    feedId = article.feedId,
                    guid = article.guid,
                    title = article.title,
                    author = article.author,
                    link = article.link,
                    summary = article.summary,
                    contentHtml = article.contentHtml,
                    plainText = article.plainText,
                    imageUrl = article.imageUrl,
                    publishedAt = article.publishedAt,
                    readingMinutes = article.readingMinutes,
                    fetchedAt = article.fetchedAt
                )
            }
        }
    }

    @Query("UPDATE articles SET isRead = :isRead WHERE id = :articleId")
    suspend fun setRead(articleId: Long, isRead: Boolean)

    @Query("UPDATE articles SET isStarred = :isStarred WHERE id = :articleId")
    suspend fun setStarred(articleId: Long, isStarred: Boolean)

    @Query("UPDATE articles SET isRead = 1 WHERE feedId IN (SELECT id FROM feeds WHERE (:categoryId IS NULL OR categoryId = :categoryId))")
    suspend fun markAllRead(categoryId: Long?)

    @Query("UPDATE articles SET translatedTitle = :translatedTitle, translatedText = :translatedText WHERE id = :articleId")
    suspend fun saveTranslation(articleId: Long, translatedTitle: String?, translatedText: String?)
}

@Dao
interface EpisodeDao {
    @Query(
        """
        SELECT e.*, f.title AS feedTitle, f.imageUrl AS feedImageUrl, f.categoryId AS categoryId, c.name AS categoryName
        FROM episodes e
        INNER JOIN feeds f ON e.feedId = f.id
        LEFT JOIN categories c ON f.categoryId = c.id
        WHERE (:categoryId IS NULL OR f.categoryId = :categoryId)
          AND (:onlyDownloaded = 0 OR e.downloadState = 3)
          AND (:onlyStarred = 0 OR e.isStarred = 1)
          AND (:query = '' OR e.title LIKE '%' || :query || '%' OR f.title LIKE '%' || :query || '%')
        ORDER BY e.publishedAt DESC
        """
    )
    fun observeFilteredEpisodes(
        categoryId: Long?,
        onlyDownloaded: Boolean,
        onlyStarred: Boolean,
        query: String
    ): Flow<List<EpisodeWithFeed>>

    @Query(
        """
        SELECT e.*, f.title AS feedTitle, f.imageUrl AS feedImageUrl, f.categoryId AS categoryId, c.name AS categoryName
        FROM episodes e
        INNER JOIN feeds f ON e.feedId = f.id
        LEFT JOIN categories c ON f.categoryId = c.id
        WHERE e.downloadState IN (1, 2, 3, 4)
        ORDER BY e.downloadState ASC, e.publishedAt DESC
        """
    )
    fun observeDownloadQueueEpisodes(): Flow<List<EpisodeWithFeed>>

    @Query(
        """
        SELECT e.*, f.title AS feedTitle, f.imageUrl AS feedImageUrl, f.categoryId AS categoryId, c.name AS categoryName
        FROM episodes e
        INNER JOIN feeds f ON e.feedId = f.id
        LEFT JOIN categories c ON f.categoryId = c.id
        WHERE e.id = :episodeId
        """
    )
    fun observeEpisodeById(episodeId: Long): Flow<EpisodeWithFeed?>

    @Query(
        """
        SELECT e.*, f.title AS feedTitle, f.imageUrl AS feedImageUrl, f.categoryId AS categoryId, c.name AS categoryName
        FROM episodes e
        INNER JOIN feeds f ON e.feedId = f.id
        LEFT JOIN categories c ON f.categoryId = c.id
        WHERE e.id = :episodeId
        """
    )
    suspend fun getEpisodeWithFeedById(episodeId: Long): EpisodeWithFeed?

    @Query("SELECT * FROM episodes WHERE mediaUrl = :mediaUrl LIMIT 1")
    suspend fun getByMediaUrl(mediaUrl: String): EpisodeEntity?

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun getById(id: Long): EpisodeEntity?

    @Query("SELECT * FROM episodes WHERE feedId = :feedId ORDER BY publishedAt DESC LIMIT :limit")
    suspend fun getLatestEpisodesForFeed(feedId: Long, limit: Int): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE feedId = :feedId AND downloadState IN (1, 2, 3) ORDER BY publishedAt DESC")
    suspend fun getCachedOrQueuedForFeed(feedId: Long): List<EpisodeEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(episode: EpisodeEntity): Long

    @Query(
        """
        UPDATE episodes
        SET title = :title, description = :description, mimeType = :mimeType, isVideo = :isVideo,
            imageUrl = :imageUrl, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
            publishedAt = :publishedAt, transcriptUrl = :transcriptUrl, transcriptType = :transcriptType
        WHERE feedId = :feedId AND guid = :guid
        """
    )
    suspend fun refreshEpisodeMetadata(
        feedId: Long,
        guid: String,
        title: String,
        description: String,
        mimeType: String,
        isVideo: Boolean,
        imageUrl: String?,
        durationMs: Long,
        publishedAt: Long,
        transcriptUrl: String?,
        transcriptType: String?
    )

    @Transaction
    suspend fun upsertPreservingState(episodes: List<EpisodeEntity>) {
        for (episode in episodes) {
            val rowId = insertIgnore(episode)
            if (rowId == -1L) {
                refreshEpisodeMetadata(
                    feedId = episode.feedId,
                    guid = episode.guid,
                    title = episode.title,
                    description = episode.description,
                    mimeType = episode.mimeType,
                    isVideo = episode.isVideo,
                    imageUrl = episode.imageUrl,
                    durationMs = episode.durationMs,
                    publishedAt = episode.publishedAt,
                    transcriptUrl = episode.transcriptUrl,
                    transcriptType = episode.transcriptType
                )
            }
        }
    }

    @Query("UPDATE episodes SET positionMs = :positionMs, durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END WHERE id = :episodeId")
    suspend fun updatePlaybackPosition(episodeId: Long, positionMs: Long, durationMs: Long)

    @Query("UPDATE episodes SET isPlayed = :isPlayed WHERE id = :episodeId")
    suspend fun setPlayed(episodeId: Long, isPlayed: Boolean)

    @Query("UPDATE episodes SET isStarred = :isStarred WHERE id = :episodeId")
    suspend fun setStarred(episodeId: Long, isStarred: Boolean)

    @Query("UPDATE episodes SET downloadState = :state, downloadProgress = :progress WHERE id = :episodeId")
    suspend fun updateDownloadState(episodeId: Long, state: Int, progress: Float)

    @Query("UPDATE episodes SET downloadState = :state, downloadProgress = :progress WHERE mediaUrl = :mediaUrl")
    suspend fun updateDownloadStateByUrl(mediaUrl: String, state: Int, progress: Float)

    @Query("UPDATE episodes SET localTranscriptLoaded = :loaded WHERE id = :episodeId")
    suspend fun setTranscriptLoaded(episodeId: Long, loaded: Boolean)
}

@Dao
interface SubtitleCueDao {
    @Query("SELECT * FROM subtitle_cues WHERE episodeId = :episodeId ORDER BY startMs ASC, id ASC")
    fun observeCuesForEpisode(episodeId: Long): Flow<List<SubtitleCueEntity>>

    @Query("SELECT * FROM subtitle_cues WHERE episodeId = :episodeId ORDER BY startMs ASC, id ASC")
    suspend fun getCuesOnce(episodeId: Long): List<SubtitleCueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(cues: List<SubtitleCueEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(cue: SubtitleCueEntity): Long

    @Query("DELETE FROM subtitle_cues WHERE episodeId = :episodeId AND sourceType = :sourceType")
    suspend fun deleteByEpisodeAndSource(episodeId: Long, sourceType: String)

    @Query("DELETE FROM subtitle_cues WHERE episodeId = :episodeId")
    suspend fun deleteAllForEpisode(episodeId: Long)

    @Transaction
    suspend fun replaceCuesForEpisode(episodeId: Long, sourceType: String, cues: List<SubtitleCueEntity>) {
        deleteByEpisodeAndSource(episodeId, sourceType)
        if (cues.isNotEmpty()) {
            insertAll(cues)
        }
    }

    @Query("UPDATE subtitle_cues SET translatedText = :translatedText WHERE id = :cueId")
    suspend fun updateTranslation(cueId: Long, translatedText: String?)
}
