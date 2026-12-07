package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        CategoryEntity::class,
        FeedEntity::class,
        ArticleEntity::class,
        EpisodeEntity::class,
        SubtitleCueEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class FolioCastDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun subtitleCueDao(): SubtitleCueDao

    companion object {
        @Volatile
        private var INSTANCE: FolioCastDatabase? = null

        fun getInstance(context: Context): FolioCastDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(appContext: Context): FolioCastDatabase {
            return Room.databaseBuilder(
                appContext,
                FolioCastDatabase::class.java,
                "foliocast_offline.db"
            )
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            val dao = getInstance(appContext).categoryDao()
                            if (dao.count() == 0) {
                                dao.insert(CategoryEntity(name = "科技与工程", sortOrder = 0, colorHex = 0xFFB44C28))
                                dao.insert(CategoryEntity(name = "人文社论", sortOrder = 1, colorHex = 0xFF4A6B57))
                                dao.insert(CategoryEntity(name = "外语播客", sortOrder = 2, colorHex = 0xFF8C5E3C))
                                dao.insert(CategoryEntity(name = "精选随笔", sortOrder = 3, colorHex = 0xFF5A5D7A))
                            }
                        }
                    }
                })
                .build()
        }
    }
}
