package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openreader.app.data.BookSource
import com.openreader.app.data.SourceImport
import com.openreader.app.graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SourcesViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = app.graph
    private val store = graph.store

    val sources: StateFlow<List<BookSource>> = store.sources.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList()
    )

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun importJson(json: String, onSuccess: () -> Unit = {}) {
        when (val result = SourceImport.parse(json)) {
            is SourceImport.ImportResult.Success -> {
                viewModelScope.launch {
                    store.addSources(result.sources)
                    _message.value = "成功导入 ${result.sources.size} 个书源"
                    onSuccess()
                }
            }
            is SourceImport.ImportResult.Failure -> {
                _message.value = "导入失败：${result.message}"
            }
        }
    }

    fun addExample() {
        importJson(SourceImport.exampleJson)
    }

    fun toggle(source: BookSource, enabled: Boolean) {
        viewModelScope.launch { store.setSourceEnabled(source.id, enabled) }
    }

    fun remove(sourceId: String) {
        viewModelScope.launch { store.removeSource(sourceId) }
    }

    fun clearMessage() {
        _message.value = null
    }

    class Factory(private val app: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SourcesViewModel(app) as T
    }
}
