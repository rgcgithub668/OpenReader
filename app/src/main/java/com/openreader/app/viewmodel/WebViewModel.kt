package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openreader.app.graph
import com.openreader.app.web.ArticleExtractor
import com.openreader.app.web.CatalogDetector
import com.openreader.app.web.SearchEngine
import com.openreader.app.web.UrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WebUiState(
    val url: String = "",
    val title: String = "",
    val progress: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val extracting: Boolean = false,
    val manualOnly: Boolean = false
)

/**
 * 内置浏览器状态机：加载网页 -> 页面完成后取 HTML -> 自动提取正文（搜索结果页 / 错误页跳过）
 * -> 保存为网页书并发出「进入阅读模式」事件。
 */
class WebViewModel(app: Application, initialUrl: String) : AndroidViewModel(app) {

    private val graph = app.graph

    private val _state = MutableStateFlow(WebUiState(url = initialUrl, loading = true))
    val state: StateFlow<WebUiState> = _state

    private val _openReader = MutableSharedFlow<Pair<String, Int>>(extraBufferCapacity = 2)
    val openReader: SharedFlow<Pair<String, Int>> = _openReader

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    val httpsOnly: StateFlow<Boolean> = graph.store.httpsOnly
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private var errorForUrl: String? = null
    private var handledUrl: String? = null

    fun onPageStarted(url: String) {
        errorForUrl = null
        _state.update { it.copy(url = url, loading = true, error = null, progress = 0, manualOnly = false) }
    }

    fun onTitle(title: String) {
        if (title.isNotBlank()) _state.update { it.copy(title = title) }
    }

    fun onProgress(progress: Int) {
        _state.update { it.copy(progress = progress.coerceIn(0, 100)) }
    }

    fun onError(message: String) {
        errorForUrl = _state.value.url
        _state.update { it.copy(error = message.ifBlank { "页面加载失败" }, loading = false, extracting = false) }
    }

    fun onPageFinished(url: String, title: String) {
        _state.update { it.copy(url = url, title = title.ifBlank { it.title }, loading = false, progress = 100) }
        if (UrlPolicy.isHttpUrl(url)) {
            viewModelScope.launch { graph.history.recordBrowse(url, title) }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    /** 解析地址栏输入：网址/裸域名直接打开，其它走当前搜索引擎。 */
    suspend fun resolveAddress(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val onlyHttps = graph.store.httpsOnly.first()
        val direct = UrlPolicy.normalizeInputUrl(text)
        if (direct != null) {
            if (!UrlPolicy.isAllowed(direct, onlyHttps)) {
                _message.value = "已开启仅 HTTPS，已拦截明文链接"
                return null
            }
            return direct
        }
        val engine = SearchEngine.fromId(graph.store.searchEngine.first())
        val searchUrl = engine.buildUrl(text)
        if (!UrlPolicy.isAllowed(searchUrl, onlyHttps)) {
            _message.value = "已开启仅 HTTPS，已拦截明文链接"
            return null
        }
        viewModelScope.launch { graph.history.recordSearch(text) }
        return searchUrl
    }

    /**
     * WebView 取到 HTML 后调用。manual=false 为页面完成后的自动尝试，manual=true 为用户点「阅读模式」。
     */
    fun onHtml(url: String, title: String, html: String?, manual: Boolean) {
        if (!UrlPolicy.isHttpUrl(url)) return
        if (html.isNullOrBlank()) {
            _state.update { it.copy(extracting = false) }
            if (manual) _message.value = "页面内容为空，无法提取"
            return
        }
        if (!manual) {
            if (url == errorForUrl || url == handledUrl) return
            if (SearchEngine.isSearchResultsUrl(url)) {
                handledUrl = url
                _state.update { it.copy(manualOnly = true) }
                return
            }
        }
        _state.update { it.copy(extracting = true) }

        viewModelScope.launch {
            val parsed = withContext(Dispatchers.Default) {
                val extracted = ArticleExtractor.extract(html, url, manual)
                val catalog = if (manual || extracted != null) CatalogDetector.detect(html, url) else emptyList()
                Pair(extracted, catalog)
            }
            val extracted = parsed.first
            val catalog = parsed.second
            if (!manual) handledUrl = url
            _state.update { it.copy(extracting = false) }

            if (extracted == null && catalog.isEmpty()) {
                _state.update { it.copy(manualOnly = true) }
                if (manual) _message.value = "未识别到正文，可能不是文章页"
                return@launch
            }

            val saved = withContext(Dispatchers.IO) {
                graph.repo.saveWebPage(
                    url = url,
                    pageTitle = title.ifBlank { extracted?.title ?: "网页" },
                    site = UrlPolicy.hostOf(url),
                    extracted = extracted,
                    catalog = catalog,
                    inLibrary = false
                )
            }
            if (saved == null) {
                _state.update { it.copy(manualOnly = true) }
                return@launch
            }
            if (extracted != null) {
                graph.history.recordBrowse(url, extracted.title)
            }
            _openReader.emit(saved.bookId to saved.chapterIndex)
        }
    }

    class Factory(private val app: Application, private val initialUrl: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = WebViewModel(app, initialUrl) as T
    }
}
