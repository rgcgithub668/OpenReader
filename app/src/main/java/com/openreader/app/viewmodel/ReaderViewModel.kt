package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openreader.app.graph
import com.openreader.app.data.ReaderSettings
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.CacheTaskEntity
import com.openreader.app.data.db.ChapterEntity
import com.openreader.app.data.db.Origin
import com.openreader.app.playback.PlaybackState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 阅读页（本地书 / 书源书 / 网页书 / 网页阅读模式共用）：只做引擎与仓库的薄包装。 */
class ReaderViewModel(app: Application, val bookId: String) : AndroidViewModel(app) {

    private val graph = app.graph

    val book: StateFlow<BookEntity?> = graph.repo.observeBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val chapters: StateFlow<List<ChapterEntity>> = graph.repo.observeChapters(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playback: StateFlow<PlaybackState> = graph.engine.state

    val engineMessage: StateFlow<String?> = graph.engine.message

    val cacheMessage: StateFlow<String?> = graph.cacheManager.message

    val readerSettings: StateFlow<ReaderSettings> = graph.store.readerSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ReaderSettings())

    val tasks: StateFlow<List<CacheTaskEntity>> = graph.tasks.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage

    private var openedOnce = false

    /** 首次进入页面：让引擎准备这本书（同一本书已在引擎里则只处理自动播放）。 */
    fun ensureOpen() {
        if (openedOnce) return
        openedOnce = true
        viewModelScope.launch {
            val b = graph.repo.getBook(bookId) ?: return@launch
            val autoPlay = graph.pendingAutoPlay.value == bookId
            if (autoPlay) graph.pendingAutoPlay.value = null
            graph.engine.openBook(bookId, b.chapterIndex, b.sentenceIndex, autoPlay)
        }
    }

    // ---------- 排版设置 ----------
    fun setReaderSettings(settings: ReaderSettings) {
        viewModelScope.launch { graph.store.setReaderSettings(settings.sanitized()) }
    }

    // ---------- 播放代理 ----------
    fun play() = graph.engine.play()
    fun pause() = graph.engine.pause()
    fun toggle() = graph.engine.toggle()
    fun stop() = graph.engine.stop()
    fun jumpToSentence(index: Int) = graph.engine.jumpTo(index)
    fun nextSentence() = graph.engine.nextSentence()
    fun prevSentence() = graph.engine.prevSentence()
    fun nextChapter() = graph.engine.nextChapter()
    fun prevChapter() = graph.engine.prevChapter()
    fun selectChapter(index: Int) = graph.engine.selectChapter(index)
    fun reloadCurrentChapter() = graph.engine.reloadCurrentChapter()

    fun setSpeechRate(v: Float) = graph.engine.setSpeechRate(v)
    fun persistSpeechRate() = graph.engine.persistSpeechRate()
    fun setSpeechPitch(v: Float) = graph.engine.setSpeechPitch(v)
    fun persistSpeechPitch() = graph.engine.persistSpeechPitch()
    fun setSpeechVolume(v: Float) = graph.engine.setSpeechVolume(v)
    fun persistSpeechVolume() = graph.engine.persistSpeechVolume()
    fun setVoice(name: String?) = graph.engine.setVoice(name)
    fun previewVoice(name: String) = graph.engine.previewVoice(name)
    fun previewText(text: String) = graph.engine.previewText(text)
    fun setTimerMinutes(minutes: Int) = graph.engine.setTimerMinutes(minutes)
    fun setTimerChapter() = graph.engine.setTimerChapter()
    fun cancelTimer() = graph.engine.cancelTimer()

    fun consumeEngineMessage() = graph.engine.consumeMessage()
    fun consumeCacheMessage() = graph.cacheManager.consumeMessage()

    fun consumeUiMessage() {
        _uiMessage.value = null
    }

    // ---------- 书架 / 缓存 ----------
    fun addToLibrary() {
        viewModelScope.launch {
            val b = graph.repo.getBook(bookId) ?: return@launch
            if (b.inLibrary) return@launch
            graph.repo.setInLibrary(bookId, true)
            val shelf = graph.repo.firstCompatibleShelf(b.origin)
            if (shelf != null) {
                graph.repo.addToShelf(shelf.id, bookId)
                _uiMessage.value = "已加入书架 · ${shelf.name}"
            } else {
                _uiMessage.value = "已加入全部书架"
            }
        }
    }

    fun setBookShelves(shelfIds: List<String>) {
        viewModelScope.launch {
            graph.repo.setBookShelves(bookId, shelfIds)
            _uiMessage.value = "已更新所属书架"
        }
    }

    fun shelvesOfBook(onResult: (Set<String>) -> Unit) {
        viewModelScope.launch { onResult(graph.repo.shelfIdsOf(bookId).toSet()) }
    }

    fun customShelves(onResult: (List<com.openreader.app.data.db.ShelfEntity>) -> Unit) {
        viewModelScope.launch { onResult(graph.repo.getShelves()) }
    }

    fun removeFromLibrary(deleteCache: Boolean, onDone: () -> Unit) {
        viewModelScope.launch {
            if (playback.value.bookId == bookId) graph.engine.stop()
            graph.repo.removeFromLibrary(bookId, deleteCache)
            onDone()
        }
    }

    fun deleteCache() {
        viewModelScope.launch {
            graph.repo.deleteCache(bookId)
            _uiMessage.value = "已删除离线缓存"
            graph.engine.reloadCurrentChapter()
        }
    }

    fun fetchChapterNow(idx: Int) {
        viewModelScope.launch {
            val ok = graph.cacheManager.fetchNow(bookId, idx)
            if (ok) {
                _uiMessage.value = "已缓存本章，离线可读可听"
                graph.engine.reloadCurrentChapter()
            }
        }
    }

    fun enqueueChapters(indices: List<Int>) {
        if (indices.isEmpty()) return
        graph.cacheManager.enqueue(bookId, indices)
        _uiMessage.value = "已加入缓存队列（${indices.size} 章）"
    }

    fun cacheWholeBook() {
        viewModelScope.launch {
            val list = graph.repo.getChapters(bookId)
            val indices = list.filter { !it.cached || !graph.repo.chapterFileExists(bookId, it.idx) }.map { it.idx }
            if (indices.isEmpty()) {
                _uiMessage.value = "已全部缓存"
                return@launch
            }
            graph.cacheManager.enqueue(bookId, indices)
            _uiMessage.value = "已加入缓存队列（${indices.size} 章）"
        }
    }

    fun isWebBook(): Boolean = book.value?.origin == Origin.WEB

    class Factory(private val app: Application, private val bookId: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(app, bookId) as T
    }
}
