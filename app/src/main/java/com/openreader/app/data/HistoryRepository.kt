package com.openreader.app.data

import com.openreader.app.data.db.AppDatabase
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.HistoryEntity
import com.openreader.app.data.db.HistoryKind
import kotlinx.coroutines.flow.Flow

/** 搜索 / 浏览 / 阅读三类历史：同类去重并置顶，每类最多保留 200 条。 */
class HistoryRepository(private val db: AppDatabase) {

    private val dao = db.historyDao()

    fun observe(kind: String): Flow<List<HistoryEntity>> = dao.observe(kind, MAX_PER_KIND)

    fun observeRecentSearches(limit: Int = 6): Flow<List<HistoryEntity>> = dao.observe(HistoryKind.SEARCH, limit)

    suspend fun recordSearch(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        record(HistoryKind.SEARCH, k, k, "搜索", null, null)
    }

    suspend fun recordBrowse(url: String, title: String) {
        if (url.isBlank()) return
        record(HistoryKind.BROWSE, url, title.ifBlank { url }, url, url, null)
    }

    suspend fun recordRead(book: BookEntity, chapterTitle: String) {
        record(HistoryKind.READ, book.id, book.title, chapterTitle, null, book.id)
    }

    private suspend fun record(
        kind: String,
        dedupeKey: String,
        title: String,
        subtitle: String,
        url: String?,
        bookId: String?
    ) {
        val now = System.currentTimeMillis()
        dao.upsert(
            HistoryEntity(
                id = "$kind:$dedupeKey",
                kind = kind,
                dedupeKey = dedupeKey,
                title = title,
                subtitle = subtitle,
                url = url,
                bookId = bookId,
                lastAt = now
            )
        )
        val overflow = dao.idsBeyond(kind, MAX_PER_KIND)
        if (overflow.isNotEmpty()) dao.deleteByIds(overflow)
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun clear(kind: String) = dao.clear(kind)

    suspend fun recentSearches(limit: Int = 6): List<HistoryEntity> = dao.top(HistoryKind.SEARCH, limit)

    companion object {
        const val MAX_PER_KIND = 200
    }
}
