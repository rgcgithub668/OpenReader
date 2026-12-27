package com.openreader.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openreader.app.graph
import com.openreader.app.playback.PlaybackState
import com.openreader.app.tts.LexiconEntry
import com.openreader.app.tts.NormalizeConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 朗读纠错：3 个规范化开关、发音词典增删、试听。 */
class CorrectionViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = app.graph

    val config: StateFlow<NormalizeConfig> = graph.store.normalizerConfig
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NormalizeConfig())

    val lexicon: StateFlow<List<LexiconEntry>> = graph.lexicon.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playback: StateFlow<PlaybackState> = graph.engine.state

    val engineMessage: StateFlow<String?> = graph.engine.message

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun consumeMessage() {
        _message.value = null
    }

    fun consumeEngineMessage() {
        graph.engine.consumeMessage()
    }

    fun setConfig(config: NormalizeConfig) {
        viewModelScope.launch { graph.store.setNormalizerConfig(config) }
    }

    fun addEntry(word: String, replacement: String, onDone: (String?) -> Unit) {
        val w = word.trim()
        val r = replacement.trim()
        when {
            w.isEmpty() || r.isEmpty() -> onDone("词语和朗读写法都不能为空")
            w.length > 12 -> onDone("词语最多 12 个字")
            r.length > 24 -> onDone("朗读写法最多 24 个字")
            w.contains(Regex("\\s")) || r.contains(Regex("\\s")) -> onDone("不能包含空格")
            else -> viewModelScope.launch {
                val existing = graph.lexicon.find(w)
                if (existing != null && existing.builtin) {
                    onDone("「$w」是内置词条，不可覆盖")
                } else {
                    graph.lexicon.upsertCustom(w, r)
                    onDone(null)
                }
            }
        }
    }

    fun deleteEntry(word: String) {
        viewModelScope.launch { graph.lexicon.deleteCustom(word) }
    }

    fun previewText(text: String) {
        graph.engine.previewText(text)
    }
}
