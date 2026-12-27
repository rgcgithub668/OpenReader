package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openreader.app.graph
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.HistoryEntity
import com.openreader.app.playback.PlaybackState
import com.openreader.app.web.SearchEngine
import com.openreader.app.web.UrlPolicy
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 搜索首页：引擎切换、URL/关键词判定、最近搜索、继续阅读（继续听）卡片。 */
class SearchHomeViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = app.graph

    val engine: StateFlow<SearchEngine> = graph.store.searchEngine
        .map { SearchEngine.fromId(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchEngine.BING)

    val recentSearches: StateFlow<List<HistoryEntity>> = graph.history.observeRecentSearches(6)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val continueBooks: StateFlow<List<BookEntity>> = graph.repo.observeContinue(3)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playback: StateFlow<PlaybackState> = graph.engine.state

    private val _openUrl = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val openUrl: SharedFlow<String> = _openUrl

    private val _openReader = MutableSharedFlow<String>(extraBufferCapacity = 2)
    val openReader: SharedFlow<String> = _openReader

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** 从「继续阅读 / 继续听」卡片进入阅读页；autoPlay=true 时打开后自动开始朗读。 */
    fun openBook(bookId: String, autoPlay: Boolean) {
        if (autoPlay) graph.pendingAutoPlay.value = bookId
        viewModelScope.launch { _openReader.emit(bookId) }
    }

    fun selectEngine(e: SearchEngine) {
        viewModelScope.launch { graph.store.setSearchEngine(e.id) }
    }

    /** 搜索框提交：网址/裸域名直接打开，其它按当前引擎搜索并写入搜索历史。 */
    fun submit(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val direct = UrlPolicy.normalizeInputUrl(text)
        viewModelScope.launch {
            if (direct != null) {
                _openUrl.emit(direct)
            } else {
                graph.history.recordSearch(text)
                _openUrl.emit(engine.value.buildUrl(text))
            }
        }
    }

    fun searchKeyword(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        viewModelScope.launch {
            graph.history.recordSearch(k)
            _openUrl.emit(engine.value.buildUrl(k))
        }
    }

    fun removeRecent(item: HistoryEntity) {
        viewModelScope.launch { graph.history.delete(item.id) }
    }

    fun togglePlayFor(book: BookEntity) {
        val s = playback.value
        if (s.bookId == book.id) {
            if (s.playing) graph.engine.pause() else graph.engine.play()
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}
