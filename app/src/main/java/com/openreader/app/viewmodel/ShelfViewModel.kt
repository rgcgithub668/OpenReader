package com.openreader.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openreader.app.data.LocalImporter
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.Origin
import com.openreader.app.data.db.ShelfEntity
import com.openreader.app.data.db.ShelfSort
import com.openreader.app.graph
import com.openreader.app.playback.PlaybackState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 书架封面墙：全部 + 自定义书架标签、排序、显示方式、长按菜单里的移出规则。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShelfViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = app.graph

    val shelves: StateFlow<List<ShelfEntity>> = graph.repo.observeShelves()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedShelfId = MutableStateFlow<String?>(null)
    val selectedShelfId: StateFlow<String?> = _selectedShelfId

    val allBooks: StateFlow<List<BookEntity>> = graph.repo.observeLibrary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentShelf: StateFlow<ShelfEntity?> = combine(shelves, _selectedShelfId) { list, id ->
        list.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val books: StateFlow<List<BookEntity>> = combine(shelves, _selectedShelfId) { list, id ->
        list.firstOrNull { it.id == id }
    }.flatMapLatest { shelf ->
        if (shelf == null) {
            graph.repo.observeLibrary().map { graph.repo.sortBooks(it, ShelfSort.RECENT_READ) }
        } else {
            graph.repo.observeShelfBooks(shelf)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playback: StateFlow<PlaybackState> = graph.engine.state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun consumeMessage() {
        _message.value = null
    }

    fun selectShelf(id: String?) {
        _selectedShelfId.value = id
    }

    fun importLocal(uri: Uri) {
        viewModelScope.launch {
            val result = LocalImporter.import(getApplication(), uri)
            result.fold(
                onSuccess = { title -> _message.value = "已导入《$title》" },
                onFailure = { e -> _message.value = "导入失败：${e.message ?: "未知错误"}" }
            )
        }
    }

    fun createShelf(name: String, type: String, sort: String, display: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val n = name.trim()
            when {
                n.isEmpty() -> onDone("书架名称不能为空")
                n.length > 12 -> onDone("书架名称最多 12 个字")
                graph.repo.isShelfNameTaken(n, "") -> onDone("已有同名书架")
                else -> {
                    graph.repo.createShelf(n, type, sort, display)
                    onDone("")
                    _message.value = "已新建书架「$n」"
                }
            }
        }
    }

    fun updateShelf(shelf: ShelfEntity, name: String, type: String, sort: String, display: String, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val n = name.trim()
            when {
                n.isEmpty() -> onDone("书架名称不能为空")
                n.length > 12 -> onDone("书架名称最多 12 个字")
                graph.repo.isShelfNameTaken(n, shelf.id) -> onDone("已有同名书架")
                else -> {
                    val typeChanged = type != shelf.type
                    graph.repo.updateShelf(shelf.copy(name = n, type = type, sort = sort, display = display))
                    onDone("")
                    _message.value = if (typeChanged) "已保存；类型已改，不匹配的藏书已从该分组移除（书仍在全部书架）" else "已保存"
                }
            }
        }
    }

    fun deleteShelf(shelfId: String) {
        viewModelScope.launch {
            graph.repo.deleteShelf(shelfId)
            if (_selectedShelfId.value == shelfId) _selectedShelfId.value = null
            _message.value = "已解散分组，书仍在全部书架"
        }
    }

    fun removeFromShelf(shelfId: String, shelfName: String, bookId: String) {
        viewModelScope.launch {
            graph.repo.removeFromShelf(shelfId, bookId)
            _message.value = "已从《$shelfName》移出"
        }
    }

    fun setBookShelves(bookId: String, shelfIds: List<String>) {
        viewModelScope.launch {
            graph.repo.setBookShelves(bookId, shelfIds)
            _message.value = "已更新所属书架"
        }
    }

    fun shelfIdsOf(bookId: String, onResult: (Set<String>) -> Unit) {
        viewModelScope.launch { onResult(graph.repo.shelfIdsOf(bookId).toSet()) }
    }

    /** 从全部书架移出：自定义书架移出只取消关联，不删书不删缓存；全部移出走删除/保留缓存规则。 */
    fun removeFromLibrary(bookId: String, deleteCache: Boolean) {
        viewModelScope.launch {
            val playing = playback.value.bookId == bookId
            if (playing) graph.engine.stop()
            graph.repo.removeFromLibrary(bookId, deleteCache)
            _message.value = if (deleteCache) "已移出书架并删除内容" else "已移出书架，缓存已保留"
        }
    }

    fun compatibleShelvesFor(book: BookEntity, onResult: (List<ShelfEntity>) -> Unit) {
        viewModelScope.launch {
            onResult(graph.repo.getShelves().filter { it.type == Origin.ALL || it.type == book.origin })
        }
    }
}
