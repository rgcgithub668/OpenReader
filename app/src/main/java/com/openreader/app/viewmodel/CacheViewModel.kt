package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openreader.app.cache.CacheQueueState
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.CacheTaskEntity
import com.openreader.app.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 离线缓存管理页：占用统计、单本删缓存、清空、重新加入书架、仅 WiFi 开关、缓存队列面板。 */
class CacheViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = app.graph

    val books: StateFlow<List<BookEntity>> = graph.repo.observeCachedWebBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasks: StateFlow<List<CacheTaskEntity>> = graph.tasks.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val queue: StateFlow<CacheQueueState> = graph.cacheManager.state

    val wifiOnly: StateFlow<Boolean> = graph.store.wifiOnlyCache
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _totalSize = MutableStateFlow(0L)
    val totalSize: StateFlow<Long> = _totalSize

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    init {
        viewModelScope.launch {
            combine(books, tasks) { b, t -> b.sumOf { it.cachedCount.toLong() } + t.size }
                .collect {
                    _totalSize.value = withContext(Dispatchers.IO) { graph.repo.totalCacheSize() }
                }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { graph.store.setWifiOnlyCache(enabled) }
    }

    fun deleteCache(book: BookEntity) {
        viewModelScope.launch {
            if (graph.engine.state.value.bookId == book.id && graph.engine.state.value.playing) graph.engine.pause()
            graph.repo.deleteCache(book.id)
            _message.value = "已删除《${book.title}》的缓存"
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            graph.engine.pauseIfPlayingWeb()
            graph.repo.clearAllCache()
            _message.value = "已清空全部离线缓存"
        }
    }

    fun reAddToLibrary(book: BookEntity) {
        viewModelScope.launch {
            graph.repo.reAddToLibrary(book.id)
            _message.value = "已将《${book.title}》重新加入书架"
        }
    }

    fun pause() = graph.cacheManager.pause()
    fun resume() = graph.cacheManager.resume()
    fun retry(taskId: Long) = graph.cacheManager.retry(taskId)
    fun retryAllFailed() = graph.cacheManager.retryAllFailed()
    fun cancelPending() = graph.cacheManager.cancelPending()

    private fun com.openreader.app.playback.PlaybackEngine.pauseIfPlayingWeb() {
        if (state.value.origin == "WEB" && state.value.playing) pause()
    }
}
