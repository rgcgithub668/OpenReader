package com.openreader.app.data

import androidx.room.withTransaction
import com.openreader.app.data.db.AppDatabase
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.BookShelfEntity
import com.openreader.app.data.db.ChapterEntity
import com.openreader.app.data.db.Origin
import com.openreader.app.data.db.ShelfEntity
import com.openreader.app.data.db.ShelfSort
import com.openreader.app.data.db.TaskState
import com.openreader.app.web.CatalogEntry
import com.openreader.app.web.ExtractedArticle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale
import java.util.UUID

/** 网页页面保存结果：bookId + 建议打开的章节下标。 */
data class WebSaveResult(val bookId: String, val chapterIndex: Int)

/**
 * 书架仓库：书籍 / 章节元数据 / 书架分组 / 正文文件 / 进度 的唯一读写入口。
 * 所有「移出书架 / 删除缓存 / 删除书籍」规则都在这里实现，界面只调用本类方法。
 */
class LibraryRepository(
    private val db: AppDatabase,
    val chapterStore: ChapterStore,
    private val scope: CoroutineScope
) {
    private val bookDao = db.bookDao()
    private val chapterDao = db.chapterDao()
    private val shelfDao = db.shelfDao()
    private val taskDao = db.cacheTaskDao()

    // ---------- 观察 ----------
    fun observeLibrary(): Flow<List<BookEntity>> = bookDao.observeLibrary()

    fun observeContinue(limit: Int = 3): Flow<List<BookEntity>> = bookDao.observeContinue(limit)

    fun observeCachedWebBooks(): Flow<List<BookEntity>> = bookDao.observeCachedWebBooks()

    fun observeBook(id: String): Flow<BookEntity?> = bookDao.observeBook(id)

    fun observeChapters(bookId: String): Flow<List<ChapterEntity>> = chapterDao.observeChapters(bookId)

    fun observeShelves(): Flow<List<ShelfEntity>> = shelfDao.observeShelves()

    fun observeShelfBooks(shelf: ShelfEntity): Flow<List<BookEntity>> {
        return combine(bookDao.observeLibrary(), shelfDao.observeLinks(shelf.id)) { books, links ->
            val ids = links.map { it.bookId }.toSet()
            val filtered = books.filter { it.id in ids && (shelf.type == Origin.ALL || it.origin == shelf.type) }
            sortBooks(filtered, shelf.sort)
        }
    }

    // ---------- 读取 ----------
    suspend fun getBook(id: String): BookEntity? = bookDao.getBook(id)

    suspend fun getChapters(bookId: String): List<ChapterEntity> = chapterDao.getChapters(bookId)

    suspend fun getChapter(bookId: String, idx: Int): ChapterEntity? = chapterDao.getChapter(bookId, idx)

    suspend fun getShelf(id: String): ShelfEntity? = shelfDao.getShelf(id)

    suspend fun getShelves(): List<ShelfEntity> = shelfDao.getAll()

    fun readChapterText(bookId: String, idx: Int): String? = chapterStore.read(bookId, idx)

    fun chapterFileExists(bookId: String, idx: Int): Boolean = chapterStore.exists(bookId, idx)

    // ---------- 添加书籍 ----------
    suspend fun addLocalBook(book: Book): String {
        val now = System.currentTimeMillis()
        val chapters = book.chapters.mapIndexed { i, c ->
            ChapterEntity(book.id, i, c.title, null, true, c.content.length)
        }
        db.withTransaction {
            bookDao.upsert(
                BookEntity(
                    id = book.id, title = book.title, author = book.author, format = book.format,
                    origin = Origin.LOCAL, inLibrary = true, addedAt = now, chapterCount = chapters.size,
                    cachedCount = chapters.size
                )
            )
            chapterDao.insertAll(chapters)
        }
        book.chapters.forEachIndexed { i, c -> chapterStore.write(book.id, i, c.content) }
        return book.id
    }

    suspend fun addSourceBook(book: Book): String {
        val now = System.currentTimeMillis()
        val chapters = book.chapters.mapIndexed { i, c ->
            ChapterEntity(book.id, i, c.title, null, true, c.content.length)
        }
        db.withTransaction {
            bookDao.upsert(
                BookEntity(
                    id = book.id, title = book.title, author = book.author, format = book.format,
                    origin = Origin.SOURCE, sourceId = book.sourceId, inLibrary = true, addedAt = now,
                    chapterCount = chapters.size, cachedCount = chapters.size
                )
            )
            chapterDao.insertAll(chapters)
        }
        book.chapters.forEachIndexed { i, c -> chapterStore.write(book.id, i, c.content) }
        return book.id
    }

    /** 旧版 DataStore 书架数据迁移（旧 Book 已带 chapters 正文）。 */
    suspend fun importLegacyBook(book: Book, origin: String) {
        if (bookDao.getBook(book.id) != null) return
        val now = if (book.addedAt > 0) book.addedAt else System.currentTimeMillis()
        val chapters = book.chapters.mapIndexed { i, c ->
            ChapterEntity(book.id, i, c.title, null, true, c.content.length)
        }
        db.withTransaction {
            bookDao.upsert(
                BookEntity(
                    id = book.id, title = book.title, author = book.author, format = book.format,
                    origin = origin, sourceId = book.sourceId, inLibrary = true, addedAt = now,
                    chapterCount = chapters.size, cachedCount = chapters.size
                )
            )
            chapterDao.insertAll(chapters)
        }
        book.chapters.forEachIndexed { i, c -> chapterStore.write(book.id, i, c.content) }
    }

    // ---------- 网页书 / 网页文章 ----------
    /**
     * 保存网页阅读模式页面：
     * - catalog 为空：单篇文章，1 章「正文」已缓存；
     * - catalog 非空：多章网页书（简介 + 目录章节）；当前页命中目录时该章直接写入正文，否则若提取到正文则作为第 0 章「简介」。
     */
    suspend fun saveWebPage(
        url: String,
        pageTitle: String,
        site: String,
        extracted: ExtractedArticle?,
        catalog: List<CatalogEntry>,
        inLibrary: Boolean = false
    ): WebSaveResult? {
        val id = UUID.nameUUIDFromBytes(url.toByteArray(Charsets.UTF_8)).toString()
        val now = System.currentTimeMillis()
        val existing = bookDao.getBook(id)

        if (catalog.isEmpty()) {
            val art = extracted ?: return null
            val text = art.text
            if (existing == null) {
                bookDao.upsert(
                    BookEntity(
                        id = id, title = art.title.ifBlank { pageTitle.ifBlank { "网页文章" } },
                        author = site, format = "WEB", origin = Origin.WEB, sourceUrl = url, host = site,
                        inLibrary = inLibrary, addedAt = now, lastReadAt = now, chapterCount = 1, cachedCount = 1
                    )
                )
            } else {
                bookDao.upsert(
                    existing.copy(
                        title = existing.title.ifBlank { art.title },
                        author = existing.author.ifBlank { site },
                        inLibrary = existing.inLibrary || inLibrary
                    )
                )
            }
            chapterDao.upsert(ChapterEntity(id, 0, "正文", url, true, text.length))
            chapterStore.write(id, 0, text)
            return WebSaveResult(id, existing?.chapterIndex ?: 0)
        }

        val bookTitle = extracted?.title?.takeIf { it.isNotBlank() }
            ?: pageTitle.ifBlank { "网页小说" }
        val matchIdx = catalog.indexOfFirst { it.url == url }

        if (existing == null) {
            val entities = ArrayList<ChapterEntity>()
            var offset = 0
            if (extracted != null && matchIdx < 0) {
                entities.add(ChapterEntity(id, 0, "简介", url, true, extracted.text.length))
                offset = 1
            }
            catalog.forEachIndexed { i, c -> entities.add(ChapterEntity(id, i + offset, c.title, c.url, false, 0)) }
            val cachedCount = if (extracted != null) 1 else 0
            val initialChapter = if (matchIdx >= 0) matchIdx + offset else 0
            db.withTransaction {
                bookDao.upsert(
                    BookEntity(
                        id = id, title = bookTitle, author = site, format = "WEB", origin = Origin.WEB,
                        sourceUrl = url, host = site, inLibrary = inLibrary, addedAt = now, lastReadAt = now,
                        chapterIndex = initialChapter, chapterCount = entities.size, cachedCount = cachedCount
                    )
                )
                chapterDao.insertAll(entities)
            }
            if (extracted != null) {
                val target = if (matchIdx >= 0) matchIdx else 0
                chapterStore.write(id, target, extracted.text)
                chapterDao.setCached(id, target, true, extracted.text.length)
            }
            return WebSaveResult(id, initialChapter)
        }

        // 已有记录：追加新发现的目录章节，更新当前页命中章节的正文，不覆盖已有进度
        val oldChapters = chapterDao.getChapters(id).toMutableList()
        val knownUrls = oldChapters.mapNotNull { it.sourceUrl }.toMutableSet()
        for (c in catalog) {
            if (c.url !in knownUrls) {
                val newIdx = (oldChapters.maxOfOrNull { it.idx } ?: -1) + 1
                val entity = ChapterEntity(id, newIdx, c.title, c.url, false, 0)
                chapterDao.upsert(entity)
                oldChapters.add(entity)
                knownUrls.add(c.url)
            }
        }
        var targetIdx = chapterDao.getChapters(id).indexOfFirst { it.sourceUrl == url }
        if (targetIdx >= 0 && extracted != null) {
            chapterStore.write(id, targetIdx, extracted.text)
            chapterDao.setCached(id, targetIdx, true, extracted.text.length)
        }
        refreshCounts(id)
        val safeChapter = if (existing.chapterIndex in 0 until chapterDao.chapterCount(id)) existing.chapterIndex else 0
        return WebSaveResult(id, if (targetIdx >= 0 && existing.cachedCount == 0) targetIdx else safeChapter)
    }

    /** 单章写入正文并置为已缓存（缓存队列 / 联网获取单章都走这里）。 */
    suspend fun saveChapterText(bookId: String, idx: Int, text: String): Boolean {
        val chapter = chapterDao.getChapter(bookId, idx) ?: return false
        chapterStore.write(bookId, idx, text)
        chapterDao.setCached(bookId, idx, true, text.length)
        refreshCounts(bookId)
        return true
    }

    suspend fun refreshCounts(bookId: String) {
        val total = chapterDao.chapterCount(bookId)
        val cached = chapterDao.cachedCount(bookId)
        bookDao.updateCounts(bookId, total, cached)
    }

    suspend fun setChapterSourceUrl(bookId: String, idx: Int, url: String?) {
        chapterDao.setSourceUrl(bookId, idx, url)
    }

    suspend fun addOrAppendChapter(bookId: String, title: String, sourceUrl: String): Int {
        val existing = chapterDao.getChapters(bookId)
        val hit = existing.indexOfFirst { it.sourceUrl == sourceUrl }
        if (hit >= 0 && existing[hit].title == title) return hit
        val newIdx = (existing.maxOfOrNull { it.idx } ?: -1) + 1
        chapterDao.upsert(ChapterEntity(bookId, newIdx, title, sourceUrl, false, 0))
        refreshCounts(bookId)
        return newIdx
    }

    suspend fun ensureWebBookInLibrary(bookId: String): Boolean {
        val book = bookDao.getBook(bookId) ?: return false
        if (!book.inLibrary) bookDao.setInLibrary(bookId, true, System.currentTimeMillis())
        return true
    }

    suspend fun setInLibrary(bookId: String, inLibrary: Boolean) {
        val book = bookDao.getBook(bookId) ?: return
        bookDao.setInLibrary(bookId, inLibrary, book.lastReadAt)
    }

    // ---------- 进度（节流 500ms 写盘） ----------
    private val progressLock = Any()
    private var pendingBookId: String? = null
    private var pendingChapter = 0
    private var pendingSentence = 0
    private var progressJob: Job? = null

    fun saveProgress(bookId: String, chapterIndex: Int, sentenceIndex: Int) {
        synchronized(progressLock) {
            pendingBookId = bookId
            pendingChapter = chapterIndex
            pendingSentence = sentenceIndex
            if (progressJob?.isActive == true) return
            progressJob = scope.launch {
                delay(500)
                flushPending()
            }
        }
    }

    suspend fun flushProgress() {
        val job: Job?
        synchronized(progressLock) {
            job = progressJob
            progressJob = null
        }
        job?.cancel()
        flushPending()
    }

    private suspend fun flushPending() {
        val bookId: String
        val chapter: Int
        val sentence: Int
        synchronized(progressLock) {
            bookId = pendingBookId ?: return
            chapter = pendingChapter
            sentence = pendingSentence
            pendingBookId = null
        }
        bookDao.saveProgress(bookId, chapter, sentence, System.currentTimeMillis())
    }

    // ---------- 书架管理 ----------
    suspend fun createShelf(name: String, type: String, sort: String, display: String): String {
        val id = "shelf-" + UUID.randomUUID().toString()
        shelfDao.upsert(ShelfEntity(id, name.trim(), type, sort, display, System.currentTimeMillis()))
        return id
    }

    suspend fun isShelfNameTaken(name: String, exceptId: String): Boolean =
        shelfDao.countByName(name.trim(), exceptId) > 0

    suspend fun updateShelf(shelf: ShelfEntity) {
        shelfDao.upsert(shelf)
        if (shelf.type != Origin.ALL) {
            val books = bookDao.getAll().associateBy { it.id }
            shelfDao.linksOfShelf(shelf.id).forEach { link ->
                if (books[link.bookId]?.origin != shelf.type) shelfDao.unlink(shelf.id, link.bookId)
            }
        }
    }

    suspend fun deleteShelf(shelfId: String) {
        db.withTransaction {
            shelfDao.clearShelfLinks(shelfId)
            shelfDao.delete(shelfId)
        }
    }

    /** 把书加入某个自定义书架（类型不匹配返回 false）。 */
    suspend fun addToShelf(shelfId: String, bookId: String): Boolean {
        val shelf = shelfDao.getShelf(shelfId) ?: return false
        val book = bookDao.getBook(bookId) ?: return false
        if (shelf.type != Origin.ALL && shelf.type != book.origin) return false
        shelfDao.link(BookShelfEntity(bookId, shelfId, System.currentTimeMillis()))
        return true
    }

    suspend fun removeFromShelf(shelfId: String, bookId: String) {
        shelfDao.unlink(shelfId, bookId)
    }

    suspend fun shelfIdsOf(bookId: String): List<String> = shelfDao.shelfIdsOf(bookId)

    /** 用给定的书架集合替换一本书的全部自定义书架关联（只接受类型匹配的书架）。 */
    suspend fun setBookShelves(bookId: String, shelfIds: List<String>) {
        val book = bookDao.getBook(bookId) ?: return
        val shelves = shelfDao.getAll().associateBy { it.id }
        db.withTransaction {
            shelfDao.clearBookLinks(bookId)
            shelfIds.distinct().forEach { sid ->
                val shelf = shelves[sid] ?: return@forEach
                if (shelf.type == Origin.ALL || shelf.type == book.origin) {
                    shelfDao.link(BookShelfEntity(bookId, sid, System.currentTimeMillis()))
                }
            }
        }
    }

    /** 返回与新书来源类型匹配的第一个自定义书架（类型为「全部」或与来源一致；没有则 null）。 */
    suspend fun firstCompatibleShelf(origin: String): ShelfEntity? =
        shelfDao.getAll().firstOrNull { it.type == Origin.ALL || it.type == origin }

    // ---------- 移出 / 删除规则 ----------
    suspend fun removeFromLibrary(bookId: String, deleteCache: Boolean = true) {
        val book = bookDao.getBook(bookId) ?: return
        when (book.origin) {
            Origin.WEB -> {
                if (deleteCache || book.cachedCount == 0) {
                    purgeBook(bookId)
                } else {
                    bookDao.setInLibrary(bookId, false, book.lastReadAt)
                    shelfDao.clearBookLinks(bookId)
                    taskDao.deleteByBook(bookId)
                }
            }
            else -> purgeBook(bookId)
        }
    }

    suspend fun purgeBook(bookId: String) {
        chapterStore.deleteBook(bookId)
        db.withTransaction {
            chapterDao.deleteByBook(bookId)
            shelfDao.clearBookLinks(bookId)
            taskDao.deleteByBook(bookId)
            bookDao.delete(bookId)
        }
    }

    /** 删除某本书的离线缓存；不在书架的书连同记录一起清理；在书架的书保留条目与目录（cached=false）。 */
    suspend fun deleteCache(bookId: String) {
        val book = bookDao.getBook(bookId) ?: return
        chapterStore.deleteBook(bookId)
        chapterDao.clearCached(bookId)
        taskDao.deleteByBook(bookId)
        if (book.inLibrary) {
            bookDao.updateCounts(bookId, chapterDao.chapterCount(bookId), 0)
        } else {
            purgeBook(bookId)
        }
    }

    suspend fun clearAllCache() {
        bookDao.getAll().forEach { book ->
            if (book.origin == Origin.WEB) deleteCache(book.id)
        }
    }

    suspend fun reAddToLibrary(bookId: String) {
        val book = bookDao.getBook(bookId) ?: return
        bookDao.setInLibrary(bookId, true, maxOf(book.lastReadAt, System.currentTimeMillis()))
        refreshCounts(bookId)
    }

    fun cacheSizeOf(bookId: String): Long = chapterStore.sizeOfBook(bookId)

    fun totalCacheSize(): Long = chapterStore.totalSize()

    // ---------- 排序 ----------
    fun sortBooks(books: List<BookEntity>, sort: String): List<BookEntity> = when (sort) {
        ShelfSort.RECENT_ADDED -> books.sortedWith(
            compareByDescending<BookEntity> { it.addedAt }.thenBy { it.title }
        )
        ShelfSort.TITLE -> {
            val collator = Collator.getInstance(Locale.CHINA)
            books.sortedWith { a, b -> collator.compare(a.title, b.title) }
        }
        else -> books.sortedWith(
            compareByDescending<BookEntity> { it.lastReadAt }.thenByDescending { it.addedAt }
        )
    }

    suspend fun touchLastRead(bookId: String) {
        val book = bookDao.getBook(bookId) ?: return
        bookDao.saveProgress(bookId, book.chapterIndex, book.sentenceIndex, System.currentTimeMillis())
    }

    suspend fun pendingTaskCount(bookId: String): Int = taskDao.getAll().count {
        it.bookId == bookId && (it.state == TaskState.QUEUED || it.state == TaskState.RUNNING)
    }
}
