package com.openreader.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 书籍来源类型（自定义书架的类型过滤共用同一套取值，ALL 表示不限类型）。 */
object Origin {
    const val LOCAL = "LOCAL"
    const val WEB = "WEB"
    const val SOURCE = "SOURCE"
    const val ALL = "ALL"

    fun label(origin: String): String = when (origin) {
        LOCAL -> "本地"
        WEB -> "网页"
        SOURCE -> "书源"
        else -> "全部"
    }
}

object ShelfSort {
    const val RECENT_READ = "RECENT_READ"
    const val RECENT_ADDED = "RECENT_ADDED"
    const val TITLE = "TITLE"

    fun label(sort: String): String = when (sort) {
        RECENT_ADDED -> "最近添加"
        TITLE -> "书名"
        else -> "最近阅读"
    }
}

object ShelfDisplay {
    const val GRID = "GRID"
    const val LIST = "LIST"
}

object HistoryKind {
    const val SEARCH = "SEARCH"
    const val BROWSE = "BROWSE"
    const val READ = "READ"
}

object TaskState {
    const val QUEUED = "QUEUED"
    const val RUNNING = "RUNNING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String = "",
    val format: String = "TXT",
    val origin: String = Origin.LOCAL,
    val sourceId: String? = null,
    val sourceUrl: String? = null,
    val host: String = "",
    val inLibrary: Boolean = true,
    val addedAt: Long = 0L,
    val lastReadAt: Long = 0L,
    val chapterIndex: Int = 0,
    val sentenceIndex: Int = 0,
    val chapterCount: Int = 0,
    val cachedCount: Int = 0
)

@Entity(tableName = "chapters", primaryKeys = ["bookId", "idx"])
data class ChapterEntity(
    val bookId: String,
    val idx: Int,
    val title: String,
    val sourceUrl: String? = null,
    val cached: Boolean = false,
    val charCount: Int = 0
)

@Entity(tableName = "shelves")
data class ShelfEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String = Origin.ALL,
    val sort: String = ShelfSort.RECENT_READ,
    val display: String = ShelfDisplay.GRID,
    val createdAt: Long = 0L
)

@Entity(tableName = "book_shelf", primaryKeys = ["bookId", "shelfId"])
data class BookShelfEntity(
    val bookId: String,
    val shelfId: String,
    val addedAt: Long = 0L
)

@Entity(tableName = "history", indices = [Index(value = ["kind", "lastAt"])])
data class HistoryEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val dedupeKey: String,
    val title: String,
    val subtitle: String = "",
    val url: String? = null,
    val bookId: String? = null,
    val lastAt: Long = 0L
)

@Entity(
    tableName = "cache_tasks",
    indices = [Index(value = ["bookId", "chapterIdx"], unique = true)]
)
data class CacheTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: String,
    val chapterIdx: Int,
    val state: String = TaskState.QUEUED,
    val attempts: Int = 0,
    val error: String? = null,
    val updatedAt: Long = 0L
)

@Entity(tableName = "lexicon")
data class LexiconEntity(
    @PrimaryKey val word: String,
    val replacement: String,
    val builtin: Boolean = false
)
