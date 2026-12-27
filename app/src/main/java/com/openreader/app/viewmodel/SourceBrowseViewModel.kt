package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openreader.app.data.BookSource
import com.openreader.app.data.FeedService
import com.openreader.app.data.SourceItem
import com.openreader.app.graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SourceBrowseViewModel(app: Application, private val sourceId: String) : AndroidViewModel(app) {
    private val graph = app.graph
    private val store = graph.store

    private val _source = MutableStateFlow<BookSource?>(null)
    val source: StateFlow<BookSource?> = _source

    private val _items = MutableStateFlow<List<SourceItem>>(emptyList())
    val items: StateFlow<List<SourceItem>> = _items

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _importedBookId = MutableStateFlow<String?>(null)
    val importedBookId: StateFlow<String?> = _importedBookId

    private val _importingItemId = MutableStateFlow<String?>(null)
    val importingItemId: StateFlow<String?> = _importingItemId

    init {
        refresh("")
    }

    fun refresh(query: String) {
        viewModelScope.launch {
            val src = store.sources.first().firstOrNull { it.id == sourceId }
            if (src == null) {
                _error.value = "书源不存在或已删除"
                return@launch
            }
            _source.value = src
            _loading.value = true
            _error.value = null
            try {
                _items.value = FeedService.fetchItems(src, query)
            } catch (e: Exception) {
                _error.value = "获取失败：${e.message ?: "网络或解析错误"}"
                _items.value = emptyList()
            } finally {
                _loading.value = false
            }
        }
    }

    fun importItem(item: SourceItem) {
        val src = _source.value ?: return
        if (_importingItemId.value != null) return
        viewModelScope.launch {
            _importingItemId.value = item.id
            try {
                val book = FeedService.loadBook(src, item)
                if (book == null) {
                    _error.value = "无法读取《${item.title}》的内容"
                } else {
                    graph.repo.addSourceBook(book)
                    _importedBookId.value = book.id
                }
            } catch (e: Exception) {
                _error.value = "导入失败：${e.message ?: "网络或解析错误"}"
            } finally {
                _importingItemId.value = null
            }
        }
    }

    fun consumeImported() {
        _importedBookId.value = null
    }

    fun clearError() {
        _error.value = null
    }

    class Factory(private val app: Application, private val sourceId: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SourceBrowseViewModel(app, sourceId) as T
    }
}
