package com.openreader.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        ShelfEntity::class,
        BookShelfEntity::class,
        HistoryEntity::class,
        CacheTaskEntity::class,
        LexiconEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun shelfDao(): ShelfDao
    abstract fun historyDao(): HistoryDao
    abstract fun cacheTaskDao(): CacheTaskDao
    abstract fun lexiconDao(): LexiconDao

    companion object {
        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "openreader.db")
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
