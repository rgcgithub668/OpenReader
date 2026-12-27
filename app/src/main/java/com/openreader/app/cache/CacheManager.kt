package com.openreader.app.cache

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.openreader.app.data.AppStore
import com.openreader.app.data.CacheTaskRepository
import com.openreader.app.data.LibraryRepository
import com.openreader.app.data.db.CacheTaskEntity
import com.openreader.app.data.db.TaskState
import com.openreader.app.web.ArticleExtractor
import com.openreader.app.web.PageFetcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 缓存队列对界面暴露的状态（进度、等待 WiFi、失败数）。 */
data class CacheQueueState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val waitingWifi: Boolean = false,
    val currentBookId: String? = null,
    val currentBookTitle: String = "",
    val currentChapterTitle: String = "",
    val currentChapterIdx: Int = -1,
    val queued: Int = 0,
    val done: Int = 0,
    val failed: Int = 0
)

/**
 * 应用级缓存管理器：单并发串行队列，进程重启后把 RUNNING 复位为 QUEUED 继续。
 * 任务状态落库在 cache_tasks；正文写入 filesDir/books/{bookId}/{idx}.txt。
 */
class CacheManager(
    private val context: Context,
    private val repo: LibraryRepository,
    private val tasks: CacheTaskRepository,
    private val store: AppStore,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(CacheQueueState())
    val state: StateFlow<CacheQueueState> = _state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    @Volatile
    private var paused = false

    @Volatile
    private var started = false

    fun consumeMessage() {
        _message.value = null
    }

    fun start() {
        if (started) return
        started = true
        scope.launch {
            tasks.observeAll().collect { list -> updateStats(list) }
        }
        scope.launch {
            tasks.resetRunningToQueued()
            workerLoop()
        }
    }

    private fun updateStats(list: List<CacheTaskEntity>) {
        _state.update {
            it.copy(
                queued = list.count { t -> t.state == TaskState.QUEUED },
                done = list.count { t -> t.state == TaskState.DONE },
                failed = list.count { t -> t.state == TaskState.FAILED }
            )
        }
    }

    fun enqueue(bookId: String, indices: List<Int>) {
        if (indices.isEmpty()) return
        scope.launch {
            tasks.enqueue(bookId, indices)
            _state.update { it.copy(running = true, paused = false) }
            paused = false
        }
    }

    fun pause() {
        paused = true
        _state.update { it.copy(paused = true) }
    }

    fun resume() {
        paused = false
        _state.update { it.copy(paused = false) }
    }

    fun retry(taskId: Long) {
        scope.launch { tasks.requeueFailed(taskId) }
    }

    fun retryAllFailed() {
        scope.launch { tasks.requeueAllFailed() }
    }

    fun cancelPending() {
        scope.launch { tasks.cancelPending() }
    }

    private fun isOnWifi(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun workerLoop() {
        while (scope.isActive) {
            try {
                if (paused) {
                    delay(400)
                    continue
                }
                val task = tasks.nextQueued()
                if (task == null) {
                    val s = _state.value
                    if (s.running || s.waitingWifi) {
                        _state.update {
                            it.copy(running = false, waitingWifi = false, currentBookId = null, currentChapterIdx = -1, currentBookTitle = "", currentChapterTitle = "")
                        }
                    }
                    delay(600)
                    continue
                }
                val wifiOnly = store.wifiOnlyCache.first()
                if (wifiOnly && !isOnWifi()) {
                    _state.update { it.copy(running = true, waitingWifi = true) }
                    delay(800)
                    continue
                }
                process(task)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                delay(800)
            }
        }
    }

    private suspend fun process(task: CacheTaskEntity) {
        val book = repo.getBook(task.bookId)
        val chapter = repo.getChapter(task.bookId, task.chapterIdx)
        _state.update {
            it.copy(
                running = true, waitingWifi = false,
                currentBookId = task.bookId, currentBookTitle = book?.title ?: "",
                currentChapterIdx = task.chapterIdx, currentChapterTitle = chapter?.title ?: ""
            )
        }
        val sourceUrl = chapter?.sourceUrl
        if (chapter == null || sourceUrl.isNullOrBlank()) {
            tasks.setState(task.id, TaskState.FAILED, task.attempts + 1, "缺少章节地址")
            _state.update { it.copy(currentBookId = null, currentChapterIdx = -1) }
            return
        }
        if (chapter.cached && repo.chapterFileExists(task.bookId, task.chapterIdx)) {
            tasks.setState(task.id, TaskState.DONE, task.attempts, null)
            _state.update { it.copy(currentBookId = null, currentChapterIdx = -1) }
            return
        }
        tasks.setState(task.id, TaskState.RUNNING, task.attempts, null)

        val result = withContext(Dispatchers.IO) {
            try {
                val html = PageFetcher.get(sourceUrl, store.httpsOnly.first())
                val article = ArticleExtractor.extract(html, sourceUrl, manual = true)
                if (article == null) Result.failure<String>(IllegalStateException("未识别到正文"))
                else Result.success(article.text)
            } catch (e: IOException) {
                Result.failure(IllegalStateException("网络错误"))
            } catch (e: Exception) {
                Result.failure(IllegalStateException(e.message ?: "缓存失败"))
            }
        }
        result.fold(
            onSuccess = { text ->
                val ok = repo.saveChapterText(task.bookId, task.chapterIdx, text)
                if (ok) tasks.setState(task.id, TaskState.DONE, task.attempts, null)
                else failTask(task, "章节不存在")
            },
            onFailure = { err -> failTask(task, err.message ?: "缓存失败") }
        )
        _state.update { it.copy(currentBookId = null, currentChapterIdx = -1) }
    }

    private suspend fun failTask(task: CacheTaskEntity, message: String) {
        val attempts = task.attempts + 1
        _state.update { it.copy(currentBookId = null, currentChapterIdx = -1) }
        if (attempts <= MAX_AUTO_RETRY) {
            tasks.setState(task.id, TaskState.QUEUED, attempts, message)
            delay(if (attempts == 1) 2000L else 5000L)
        } else {
            tasks.setState(task.id, TaskState.FAILED, attempts, message)
            _message.value = "缓存失败：$message"
        }
    }

    /** 单章立即联网获取（阅读模式遇到未缓存章节时的「联网获取」按钮）。 */
    suspend fun fetchNow(bookId: String, idx: Int): Boolean = withContext(Dispatchers.IO) {
        val chapter = repo.getChapter(bookId, idx) ?: return@withContext false
        val url = chapter.sourceUrl ?: return@withContext false
        try {
            val html = PageFetcher.get(url, store.httpsOnly.first())
            val article = ArticleExtractor.extract(html, url, manual = true)
            if (article == null) {
                _message.value = "未识别到正文"
                return@withContext false
            }
            repo.saveChapterText(bookId, idx, article.text)
        } catch (e: Exception) {
            _message.value = "获取失败：${e.message ?: "网络错误"}"
            return@withContext false
        }
    }

    companion object {
        private const val MAX_AUTO_RETRY = 2
    }
}
