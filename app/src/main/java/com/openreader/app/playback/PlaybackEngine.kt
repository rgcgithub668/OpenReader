package com.openreader.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.openreader.app.data.AppStore
import com.openreader.app.data.HistoryRepository
import com.openreader.app.data.LexiconRepository
import com.openreader.app.data.LibraryRepository
import com.openreader.app.tts.NormalizeConfig
import com.openreader.app.tts.PronunciationLexicon
import com.openreader.app.tts.SentenceItem
import com.openreader.app.tts.SentenceSplitter
import com.openreader.app.tts.TextNormalizer
import com.openreader.app.tts.TtsController
import com.openreader.app.tts.VoiceOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object TimerMode {
    const val OFF = "OFF"
    const val MINUTES = "MINUTES"
    const val CHAPTER = "CHAPTER"
}

/** 听书引擎对界面暴露的全部状态（单一数据源，阅读页 / 通知 / 首页卡片都观察它）。 */
data class PlaybackState(
    val bookId: String? = null,
    val bookTitle: String = "",
    val origin: String = "",
    val chapterIndex: Int = 0,
    val chapterCount: Int = 0,
    val chapterTitle: String = "",
    val items: List<SentenceItem> = emptyList(),
    val currentIndex: Int = 0,
    val playing: Boolean = false,
    val ready: Boolean = false,
    val loading: Boolean = false,
    val chapterCached: Boolean = true,
    val voices: List<VoiceOption> = emptyList(),
    val engineLabel: String? = null,
    val voiceName: String? = null,
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val speechVolume: Float = 1.0f,
    val timerMode: String = TimerMode.OFF,
    val timerRemainingMs: Long = 0L,
    val previewingVoice: String? = null
)

/**
 * 进程级播放引擎：拥有 TtsController、当前书/章/句、定时、试听、音频焦点与 noisy 广播。
 * 界面只是观察者；Activity 退出不影响朗读（前台服务持有通知与 MediaSession）。
 */
class PlaybackEngine(
    private val context: Context,
    private val repo: LibraryRepository,
    private val history: HistoryRepository,
    private val lexiconRepo: LexiconRepository,
    private val store: AppStore,
    private val scope: CoroutineScope
) : TtsController.Callback {

    private val tts = TtsController(context)

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var pausedByFocus = false

    private var normalizerConfig = NormalizeConfig()
    private var lexicon = PronunciationLexicon.EMPTY

    private var retryId: String? = null
    private var errStreak = 0

    private var timerJob: Job? = null
    private var timerEndAtMs = 0L

    private var previewReturnPlaying = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.playing) {
                pause()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (_state.value.playing) pause()
                pausedByFocus = false
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.playing) {
                    pausedByFocus = true
                    pause()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                tts.setVolume(_state.value.speechVolume * 0.3f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                tts.setVolume(_state.value.speechVolume)
                if (pausedByFocus) {
                    pausedByFocus = false
                    play()
                }
            }
        }
    }

    init {
        tts.callback = this
        try {
            ContextCompat.registerReceiver(
                context,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } catch (e: Exception) {
            // 某些 ROM 注册广播失败不影响播放
        }

        scope.launch {
            tts.ready.collect { r ->
                _state.update { it.copy(ready = r) }
            }
        }
        scope.launch {
            tts.voices.collect { v -> _state.update { it.copy(voices = v) } }
        }
        scope.launch {
            tts.engineLabel.collect { l -> _state.update { it.copy(engineLabel = l) } }
        }
        scope.launch {
            store.speechRate.collect { r ->
                _state.update { it.copy(speechRate = r) }
                tts.setSpeechRate(r)
            }
        }
        scope.launch {
            store.speechPitch.collect { p ->
                _state.update { it.copy(speechPitch = p) }
                tts.setPitch(p)
            }
        }
        scope.launch {
            store.speechVolume.collect { v ->
                _state.update { it.copy(speechVolume = v) }
                tts.setVolume(v)
            }
        }
        scope.launch {
            store.voiceName.collect { name ->
                _state.update { it.copy(voiceName = name) }
                tts.setVoice(name)
            }
        }
        scope.launch {
            store.normalizerConfig.collect { cfg ->
                normalizerConfig = cfg
                recomputeSpoken()
            }
        }
        scope.launch {
            lexiconRepo.observeAll().collect { entries ->
                lexicon = PronunciationLexicon(entries)
                recomputeSpoken()
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    // ---------------- 打开 / 加载 ----------------

    /**
     * 打开一本书并从保存的位置准备好（不自动播放，除非 autoPlay=true）。
     * 同一本书已经在引擎里时只处理自动播放，不重置当前句。
     */
    fun openBook(bookId: String, chapterIndex: Int? = null, sentenceIndex: Int? = null, autoPlay: Boolean = false) {
        val cur = _state.value
        if (cur.bookId == bookId && !cur.loading) {
            if (autoPlay && !cur.playing) play()
            return
        }
        scope.launch {
            if (cur.playing) tts.stop()
            if (cur.bookId != null) {
                repo.saveProgress(cur.bookId, cur.chapterIndex, cur.currentIndex)
                repo.flushProgress()
            }
            val book = repo.getBook(bookId)
            if (book == null) {
                _message.value = "书籍不存在或已移出"
                return@launch
            }
            val chapters = repo.getChapters(bookId)
            if (chapters.isEmpty()) {
                _state.value = PlaybackState(
                    bookId = bookId, bookTitle = book.title, origin = book.origin,
                    chapterCount = 0, chapterCached = false, loading = false,
                    ready = tts.ready.value, voices = tts.voices.value
                )
                return@launch
            }
            val targetChapter = (chapterIndex ?: book.chapterIndex).coerceIn(0, chapters.size - 1)
            val targetSentence = sentenceIndex ?: book.sentenceIndex
            _state.value = PlaybackState(
                bookId = bookId, bookTitle = book.title, origin = book.origin,
                chapterIndex = targetChapter, chapterCount = chapters.size,
                chapterTitle = chapters[targetChapter].title, loading = true,
                ready = tts.ready.value, voices = tts.voices.value, engineLabel = tts.engineLabel.value,
                speechRate = cur.speechRate, speechPitch = cur.speechPitch, speechVolume = cur.speechVolume,
                timerMode = cur.timerMode, timerRemainingMs = cur.timerRemainingMs
            )
            loadChapterInternal(bookId, targetChapter, targetSentence)
            history.recordRead(book, chapters[targetChapter].title)
            if (autoPlay) play()
        }
    }

    private suspend fun loadChapterInternal(bookId: String, chapterIdx: Int, startSentence: Int) {
        val chapters = repo.getChapters(bookId)
        val ch = chapters.getOrNull(chapterIdx)
        val text = if (ch != null && ch.cached) repo.readChapterText(bookId, chapterIdx) else null
        val items = if (text != null) buildItems(text) else emptyList()
        val safeSentence = if (items.isEmpty()) 0 else startSentence.coerceIn(0, items.size - 1)
        _state.update {
            it.copy(
                chapterIndex = chapterIdx,
                chapterCount = chapters.size,
                chapterTitle = ch?.title ?: "",
                items = items,
                currentIndex = safeSentence,
                chapterCached = ch?.cached == true && text != null,
                loading = false
            )
        }
    }

    private fun buildItems(text: String): List<SentenceItem> {
        return SentenceSplitter.split(
            text = text,
            normalize = { raw -> TextNormalizer.normalize(raw, normalizerConfig, lexicon) }
        )
    }

    /** 规范化配置或词典变化后，只重算 spoken，display 与句索引保持不变。 */
    private fun recomputeSpoken() {
        val s = _state.value
        if (s.items.isEmpty()) return
        val next = s.items.map { item ->
            val spoken = TextNormalizer.normalize(item.display, normalizerConfig, lexicon)
            if (spoken == item.spoken) item else item.copy(spoken = spoken)
        }
        if (next != s.items) _state.update { it.copy(items = next) }
    }

    // ---------------- 播放控制 ----------------

    fun play() {
        val s = _state.value
        if (s.previewingVoice != null) cancelPreviewInternal(restore = false)
        if (s.items.isEmpty()) {
            _message.value = when {
                s.loading -> "正在加载"
                !s.chapterCached && s.origin == "WEB" -> "该章节未缓存，需联网获取"
                else -> "没有可朗读的内容"
            }
            return
        }
        if (s.playing) return
        requestFocus()
        pausedByFocus = false
        _state.update { it.copy(playing = true) }
        PlaybackService.start(context)
        speakFrom(s.currentIndex)
    }

    fun pause() {
        val s = _state.value
        if (s.previewingVoice != null) {
            cancelPreviewInternal(restore = false)
            previewReturnPlaying = false
        }
        if (!s.playing) return
        _state.update { it.copy(playing = false) }
        tts.stop()
        persistNow()
    }

    fun toggle() {
        if (_state.value.playing) pause() else play()
    }

    fun stop() {
        val s = _state.value
        cancelPreviewInternal(restore = false)
        previewReturnPlaying = false
        tts.stop()
        cancelTimer()
        _state.update { it.copy(playing = false) }
        abandonFocus()
        if (s.bookId != null) {
            repo.saveProgress(s.bookId, s.chapterIndex, s.currentIndex)
            scope.launch { repo.flushProgress() }
        }
        PlaybackService.stop(context)
    }

    private fun persistNow() {
        val s = _state.value
        val bookId = s.bookId ?: return
        repo.saveProgress(bookId, s.chapterIndex, s.currentIndex)
        scope.launch { repo.flushProgress() }
    }

    private fun speakFrom(index: Int) {
        val s = _state.value
        var i = index.coerceAtLeast(0)
        while (i < s.items.size && s.items[i].spoken.isEmpty()) i++
        if (i >= s.items.size) {
            onChapterFinished()
            return
        }
        if (i != s.currentIndex) _state.update { it.copy(currentIndex = i) }
        tts.speak(s.items[i].spoken, utteranceId(i))
    }

    private fun utteranceId(index: Int): String = "or:$index"

    private fun indexOfUtterance(id: String): Int? =
        if (id.startsWith("or:")) id.removePrefix("or:").toIntOrNull() else null

    // ---------------- TTS 回调 ----------------

    override fun onTtsStart(utteranceId: String) {
        // 无需处理
    }

    override fun onTtsDone(utteranceId: String) {
        if (utteranceId == UTT_PREVIEW) {
            finishPreview()
            return
        }
        val idx = indexOfUtterance(utteranceId) ?: return
        val s = _state.value
        if (!s.playing || s.previewingVoice != null) return
        if (idx != s.currentIndex) return
        retryId = null
        errStreak = 0
        val bookId = s.bookId
        if (bookId != null) repo.saveProgress(bookId, s.chapterIndex, idx)
        speakFrom(idx + 1)
    }

    override fun onTtsError(utteranceId: String) {
        if (utteranceId == UTT_PREVIEW) {
            finishPreview()
            _message.value = "试听失败：语音引擎无法朗读"
            return
        }
        val idx = indexOfUtterance(utteranceId) ?: return
        val s = _state.value
        if (!s.playing || idx >= s.items.size) return
        if (retryId != utteranceId) {
            retryId = utteranceId
            tts.speak(s.items[idx].spoken, utteranceId)
            return
        }
        retryId = null
        errStreak++
        if (errStreak >= 3) {
            errStreak = 0
            _state.update { it.copy(playing = false) }
            _message.value = "语音引擎朗读失败，已停止"
            tts.stop()
            persistNow()
            PlaybackService.stop(context)
            return
        }
        speakFrom(idx + 1)
    }

    // ---------------- 章节结束 / 计算 ----------------

    private fun onChapterFinished() {
        val s = _state.value
        val bookId = s.bookId ?: run {
            _state.update { it.copy(playing = false) }
            return
        }
        if (s.timerMode == TimerMode.CHAPTER) {
            cancelTimer()
            tts.stop()
            val lastIdx = (s.items.size - 1).coerceAtLeast(0)
            val next = s.chapterIndex + 1
            _state.update { it.copy(playing = false) }
            if (next < s.chapterCount) {
                scope.launch {
                    repo.saveProgress(bookId, s.chapterIndex, lastIdx)
                    loadChapterInternal(bookId, next, 0)
                    repo.saveProgress(bookId, next, 0)
                    repo.flushProgress()
                    _message.value = "已播完本章，定时停止"
                }
            } else {
                scope.launch {
                    repo.saveProgress(bookId, s.chapterIndex, lastIdx)
                    repo.flushProgress()
                }
                _message.value = "已播完本章，定时停止"
            }
            return
        }

        val next = s.chapterIndex + 1
        if (next < s.chapterCount) {
            tts.stop()
            scope.launch {
                repo.saveProgress(bookId, s.chapterIndex, (s.items.size - 1).coerceAtLeast(0))
                loadChapterInternal(bookId, next, 0)
                val ns = _state.value
                if (ns.items.isEmpty()) {
                    _state.update { it.copy(playing = false) }
                    persistNow()
                    _message.value = if (ns.origin == "WEB") "下一章未缓存，请先缓存后继续" else "下一章没有可朗读的内容"
                    return@launch
                }
                _state.update { it.copy(playing = true) }
                repo.saveProgress(bookId, next, 0)
                repo.flushProgress()
                val book = repo.getBook(bookId)
                if (book != null) history.recordRead(book, ns.chapterTitle)
                speakFrom(0)
            }
        } else {
            tts.stop()
            _state.update { it.copy(playing = false) }
            scope.launch {
                repo.saveProgress(bookId, s.chapterIndex, (s.items.size - 1).coerceAtLeast(0))
                repo.flushProgress()
            }
            _message.value = "已读完"
            PlaybackService.stop(context)
        }
    }

    // ---------------- 句 / 章跳转 ----------------

    fun jumpTo(index: Int) {
        val s = _state.value
        if (index !in s.items.indices) return
        _state.update { it.copy(currentIndex = index) }
        if (s.playing) {
            tts.stop()
            retryId = null
            speakFrom(index)
        } else {
            val bookId = s.bookId
            if (bookId != null) repo.saveProgress(bookId, s.chapterIndex, index)
        }
    }

    fun nextSentence() {
        val s = _state.value
        var i = s.currentIndex + 1
        while (i < s.items.size && s.items[i].spoken.isEmpty()) i++
        if (i < s.items.size) jumpTo(i)
    }

    fun prevSentence() {
        val s = _state.value
        var i = s.currentIndex - 1
        while (i >= 0 && s.items[i].spoken.isEmpty()) i--
        if (i >= 0) jumpTo(i)
    }

    fun selectChapter(idx: Int) {
        val s = _state.value
        val bookId = s.bookId ?: return
        if (idx !in 0 until s.chapterCount) return
        val wasPlaying = s.playing
        tts.stop()
        retryId = null
        _state.update { it.copy(loading = true, playing = false) }
        if (s.previewingVoice != null) cancelPreviewInternal(restore = false)
        scope.launch {
            repo.saveProgress(bookId, s.chapterIndex, s.currentIndex)
            repo.flushProgress()
            loadChapterInternal(bookId, idx, 0)
            val ns = _state.value
            if (ns.items.isEmpty()) {
                _state.update { it.copy(playing = false) }
                _message.value = if (ns.origin == "WEB") "该章节未缓存，需联网获取" else "本章没有可朗读的内容"
                repo.saveProgress(bookId, idx, 0)
                return@launch
            }
            repo.saveProgress(bookId, idx, 0)
            val book = repo.getBook(bookId)
            if (book != null) history.recordRead(book, ns.chapterTitle)
            if (wasPlaying) play()
        }
    }

    fun nextChapter() {
        val s = _state.value
        if (s.chapterIndex + 1 < s.chapterCount) selectChapter(s.chapterIndex + 1)
    }

    fun prevChapter() {
        val s = _state.value
        if (s.chapterIndex > 0) selectChapter(s.chapterIndex - 1)
    }

    /** 章节正文缓存完成 / 联网获取后重载当前章（保留正在播放状态）。 */
    fun reloadCurrentChapter() {
        val s = _state.value
        val bookId = s.bookId ?: return
        val idx = s.chapterIndex
        val wasPlaying = s.playing
        if (wasPlaying) tts.stop()
        scope.launch {
            loadChapterInternal(bookId, idx, s.currentIndex)
            val ns = _state.value
            if (wasPlaying) {
                // 重新加载期间 playing 仍为 true，先复位再交给 play() 从当前句开始朗读
                _state.update { it.copy(playing = false) }
                if (ns.items.isNotEmpty()) play()
            }
        }
    }

    // ---------------- 参数设置 ----------------

    fun setSpeechRate(rate: Float) {
        val v = rate.coerceIn(0.5f, 2.5f)
        _state.update { it.copy(speechRate = v) }
        tts.setSpeechRate(v)
    }

    fun persistSpeechRate() {
        val v = _state.value.speechRate
        scope.launch { store.setSpeechRate(v) }
    }

    fun setSpeechPitch(pitch: Float) {
        val v = pitch.coerceIn(0.5f, 2.0f)
        _state.update { it.copy(speechPitch = v) }
        tts.setPitch(v)
    }

    fun persistSpeechPitch() {
        val v = _state.value.speechPitch
        scope.launch { store.setSpeechPitch(v) }
    }

    fun setSpeechVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        _state.update { it.copy(speechVolume = v) }
        tts.setVolume(v)
    }

    fun persistSpeechVolume() {
        val v = _state.value.speechVolume
        scope.launch { store.setSpeechVolume(v) }
    }

    fun setVoice(name: String?) {
        _state.update { it.copy(voiceName = name) }
        tts.setVoice(name)
        scope.launch { store.setVoiceName(name) }
    }

    // ---------------- 定时 ----------------

    fun setTimerMinutes(minutes: Int) {
        if (minutes <= 0) {
            cancelTimer()
            return
        }
        timerJob?.cancel()
        val total = minutes * 60_000L
        timerEndAtMs = SystemClock.elapsedRealtime() + total
        _state.update { it.copy(timerMode = TimerMode.MINUTES, timerRemainingMs = total) }
        timerJob = scope.launch {
            while (isActive) {
                val remaining = timerEndAtMs - SystemClock.elapsedRealtime()
                if (remaining <= 0) break
                _state.update { it.copy(timerRemainingMs = remaining) }
                delay(500)
            }
            timerJob = null
            if (_state.value.timerMode != TimerMode.MINUTES) return@launch
            _state.update { it.copy(timerMode = TimerMode.OFF, timerRemainingMs = 0L) }
            if (_state.value.playing) pause()
            _message.value = "定时结束，已暂停"
        }
    }

    fun setTimerChapter() {
        cancelTimer()
        _state.update { it.copy(timerMode = TimerMode.CHAPTER, timerRemainingMs = 0L) }
    }

    fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
        timerEndAtMs = 0L
        if (_state.value.timerMode != TimerMode.OFF || _state.value.timerRemainingMs != 0L) {
            _state.update { it.copy(timerMode = TimerMode.OFF, timerRemainingMs = 0L) }
        }
    }

    // ---------------- 试听 ----------------

    /** 音色试听：临时切到 name 音色朗读示例句，结束恢复原音色与原先播放状态。 */
    fun previewVoice(name: String) {
        val s = _state.value
        if (s.voices.isEmpty()) {
            _message.value = "当前引擎未返回音色列表，无法试听/切换"
            return
        }
        startPreview(SAMPLE_TEXT, name)
    }

    /** 朗读纠错页试听：用当前音色朗读规范化后的文本。 */
    fun previewText(text: String) {
        val normalized = TextNormalizer.normalize(text, normalizerConfig, lexicon)
        if (normalized.isEmpty()) {
            _message.value = "这段文本没有可朗读的内容"
            return
        }
        startPreview(normalized, null)
    }

    private fun startPreview(text: String, voiceOverride: String?) {
        val s = _state.value
        if (s.previewingVoice == null) {
            previewReturnPlaying = s.playing
        }
        if (s.playing) {
            _state.update { it.copy(playing = false) }
        }
        tts.stop()
        if (voiceOverride != null) {
            tts.setVoice(voiceOverride)
            _state.update { it.copy(previewingVoice = voiceOverride) }
        } else {
            _state.update { it.copy(previewingVoice = s.voiceName ?: CURRENT_VOICE_MARK) }
        }
        tts.speak(text, UTT_PREVIEW)
    }

    private fun finishPreview() {
        val s = _state.value
        if (s.previewingVoice == null) return
        tts.setVoice(s.voiceName)
        _state.update { it.copy(previewingVoice = null) }
        if (previewReturnPlaying && s.items.isNotEmpty()) {
            previewReturnPlaying = false
            play()
        }
    }

    private fun cancelPreviewInternal(restore: Boolean) {
        val s = _state.value
        if (s.previewingVoice == null) return
        tts.stop()
        tts.setVoice(s.voiceName)
        _state.update { it.copy(previewingVoice = null) }
        if (restore && previewReturnPlaying && s.items.isNotEmpty()) {
            previewReturnPlaying = false
            play()
        }
    }

    // ---------------- 音频焦点 ----------------

    private fun requestFocus(): Boolean {
        val granted = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        } catch (e: Exception) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        return granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(focusListener)
            }
        } catch (e: Exception) {
        }
    }

    companion object {
        const val UTT_PREVIEW = "preview"
        private const val CURRENT_VOICE_MARK = "__current__"
        private const val SAMPLE_TEXT = "这是一段试听示例，听听这个音色是否适合听书。"
    }
}
