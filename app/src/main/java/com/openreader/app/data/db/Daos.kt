package com.openreader.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books WHERE inLibrary = 1 ORDER BY lastReadAt DESC, addedAt DESC")
    fun observeLibrary(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE inLibrary = 1 AND lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT :limit")
    fun observeContinue(limit: Int): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE origin = 'WEB' AND cachedCount > 0 ORDER BY lastReadAt DESC, addedAt DESC")
    fun observeCachedWebBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    fun observeBook(id: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getBook(id: String): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun getAll(): List<BookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE books SET chapterIndex = :chapterIndex, sentenceIndex = :sentenceIndex, lastReadAt = :lastReadAt WHERE id = :id")
    suspend fun saveProgress(id: String, chapterIndex: Int, sentenceIndex: Int, lastReadAt: Long)

    @Query("UPDATE books SET inLibrary = :inLibrary, lastReadAt = :lastReadAt WHERE id = :id")
    suspend fun setInLibrary(id: String, inLibrary: Boolean, lastReadAt: Long)

    @Query("UPDATE books SET chapterIndex = :chapterIndex WHERE id = :id")
    suspend fun setChapterIndex(id: String, chapterIndex: Int)

    @Query("UPDATE books SET chapterCount = :chapterCount, cachedCount = :cachedCount WHERE id = :id")
    suspend fun updateCounts(id: String, chapterCount: Int, cachedCount: Int)
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY idx ASC")
    fun observeChapters(bookId: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY idx ASC")
    suspend fun getChapters(bookId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND idx = :idx")
    suspend fun getChapter(bookId: String, idx: Int): ChapterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chapter: ChapterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: String)

    @Query("UPDATE chapters SET cached = :cached, charCount = :charCount WHERE bookId = :bookId AND idx = :idx")
    suspend fun setCached(bookId: String, idx: Int, cached: Boolean, charCount: Int)

    @Query("UPDATE chapters SET cached = 0, charCount = 0 WHERE bookId = :bookId")
    suspend fun clearCached(bookId: String)

    @Query("UPDATE chapters SET sourceUrl = :sourceUrl WHERE bookId = :bookId AND idx = :idx")
    suspend fun setSourceUrl(bookId: String, idx: Int, sourceUrl: String?)

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId AND cached = 1")
    suspend fun cachedCount(bookId: String): Int

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId")
    suspend fun chapterCount(bookId: String): Int
}

@Dao
interface ShelfDao {
    @Query("SELECT * FROM shelves ORDER BY createdAt ASC")
    fun observeShelves(): Flow<List<ShelfEntity>>

    @Query("SELECT * FROM shelves ORDER BY createdAt ASC")
    suspend fun getAll(): List<ShelfEntity>

    @Query("SELECT * FROM shelves WHERE id = :id")
    suspend fun getShelf(id: String): ShelfEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shelf: ShelfEntity)

    @Query("DELETE FROM shelves WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM shelves WHERE name = :name AND id != :exceptId")
    suspend fun countByName(name: String, exceptId: String): Int

    @Query("SELECT * FROM book_shelf WHERE shelfId = :shelfId")
    fun observeLinks(shelfId: String): Flow<List<BookShelfEntity>>

    @Query("SELECT * FROM book_shelf WHERE shelfId = :shelfId")
    suspend fun linksOfShelf(shelfId: String): List<BookShelfEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun link(link: BookShelfEntity)

    @Query("DELETE FROM book_shelf WHERE shelfId = :shelfId AND bookId = :bookId")
    suspend fun unlink(shelfId: String, bookId: String)

    @Query("DELETE FROM book_shelf WHERE shelfId = :shelfId")
    suspend fun clearShelfLinks(shelfId: String)

    @Query("DELETE FROM book_shelf WHERE bookId = :bookId")
    suspend fun clearBookLinks(bookId: String)

    @Query("SELECT shelfId FROM book_shelf WHERE bookId = :bookId")
    suspend fun shelfIdsOf(bookId: String): List<String>
}

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: HistoryEntity)

    @Query("SELECT * FROM history WHERE kind = :kind ORDER BY lastAt DESC LIMIT :limit")
    fun observe(kind: String, limit: Int): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE kind = :kind ORDER BY lastAt DESC LIMIT :limit")
    suspend fun top(kind: String, limit: Int): List<HistoryEntity>

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM history WHERE kind = :kind")
    suspend fun clear(kind: String)

    @Query("SELECT id FROM history WHERE kind = :kind ORDER BY lastAt DESC LIMIT -1 OFFSET :keep")
    suspend fun idsBeyond(kind: String, keep: Int): List<String>

    @Query("DELETE FROM history WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)
}

@Dao
interface CacheTaskDao {
    @Query("SELECT * FROM cache_tasks ORDER BY id ASC")
    fun observeAll(): Flow<List<CacheTaskEntity>>

    @Query("SELECT * FROM cache_tasks ORDER BY id ASC")
    suspend fun getAll(): List<CacheTaskEntity>

    @Query("SELECT * FROM cache_tasks WHERE bookId = :bookId AND chapterIdx = :chapterIdx LIMIT 1")
    suspend fun find(bookId: String, chapterIdx: Int): CacheTaskEntity?

    @Query("SELECT * FROM cache_tasks WHERE state = 'QUEUED' ORDER BY id ASC LIMIT 1")
    suspend fun nextQueued(): CacheTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: CacheTaskEntity): Long

    @Query("UPDATE cache_tasks SET state = :state, attempts = :attempts, error = :error, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateState(id: Long, state: String, attempts: Int, error: String?, updatedAt: Long)

    @Query("UPDATE cache_tasks SET state = 'QUEUED' WHERE state = 'RUNNING'")
    suspend fun resetRunning()

    @Query("UPDATE cache_tasks SET state = 'QUEUED', attempts = 0, error = NULL WHERE id = :id AND state = 'FAILED'")
    suspend fun requeueFailed(id: Long)

    @Query("UPDATE cache_tasks SET state = 'QUEUED', attempts = 0, error = NULL WHERE state = 'FAILED'")
    suspend fun requeueAllFailed()

    @Query("DELETE FROM cache_tasks WHERE state IN ('QUEUED', 'RUNNING')")
    suspend fun deletePending()

    @Query("DELETE FROM cache_tasks WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: String)
}

@Dao
interface LexiconDao {
    @Query("SELECT * FROM lexicon ORDER BY builtin DESC, word ASC")
    fun observeAll(): Flow<List<LexiconEntity>>

    @Query("SELECT * FROM lexicon")
    suspend fun getAll(): List<LexiconEntity>

    @Query("SELECT COUNT(*) FROM lexicon")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: LexiconEntity)

    @Query("DELETE FROM lexicon WHERE word = :word AND builtin = 0")
    suspend fun deleteCustom(word: String)

    @Query("SELECT * FROM lexicon WHERE word = :word LIMIT 1")
    suspend fun find(word: String): LexiconEntity?
}
