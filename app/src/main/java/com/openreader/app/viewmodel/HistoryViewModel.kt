package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openreader.app.data.db.HistoryEntity
import com.openreader.app.data.db.HistoryKind
import com.openreader.app.graph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 历史记录页：浏览 / 阅读 / 搜索三个标签，单删与清空，点击回跳。 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = app.graph

    private val _kind = MutableStateFlow(HistoryKind.BROWSE)
    val kind: StateFlow<String> = _kind

    val items: StateFlow<List<HistoryEntity>> = _kind
        .flatMapLatest { graph.history.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun selectKind(k: String) {
        _kind.value = k
    }

    fun delete(item: HistoryEntity) {
        viewModelScope.launch { graph.history.delete(item.id) }
    }

    fun clearCurrent() {
        viewModelScope.launch { graph.history.clear(_kind.value) }
    }

    fun openRead(item: HistoryEntity, onOpenReader: (String) -> Unit) {
        viewModelScope.launch {
            val id = item.bookId
            val book = if (id != null) graph.repo.getBook(id) else null
            if (book != null && book.inLibrary) {
                onOpenReader(book.id)
            } else {
                _message.value = "这本书已不在书架"
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }
}
