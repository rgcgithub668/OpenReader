package com.openreader.app.tts

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** 一条可选的系统发音人信息（供界面展示）。 */
data class VoiceOption(
    val name: String,
    val locale: String
)

/**
 * 系统 TTS 引擎的薄封装：只负责初始化、参数（语速/音高/音量/音色）与单句朗读，
 * 句子调度、进度、定时、断点续听全部由 PlaybackEngine 负责。
 */
class TtsController(context: Context) {

    interface Callback {
        fun onTtsStart(utteranceId: String)
        fun onTtsDone(utteranceId: String)
        fun onTtsError(utteranceId: String)
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    private val _voices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val voices: StateFlow<List<VoiceOption>> = _voices

    private val _engineLabel = MutableStateFlow<String?>(null)
    val engineLabel: StateFlow<String?> = _engineLabel

    var callback: Callback? = null

    private var tts: TextToSpeech? = null
    private var speechRate = 1.0f
    private var pitch = 1.0f
    private var volume = 1.0f
    private var voiceName: String? = null

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            mainHandler.post { utteranceId?.let { callback?.onTtsStart(it) } }
        }

        override fun onDone(utteranceId: String?) {
            mainHandler.post { utteranceId?.let { callback?.onTtsDone(it) } }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            mainHandler.post { utteranceId?.let { callback?.onTtsError(it) } }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            mainHandler.post { utteranceId?.let { callback?.onTtsError(it) } }
        }
    }

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                val engine = tts
                val ok = status == TextToSpeech.SUCCESS && engine != null
                _ready.value = ok
                if (ok && engine != null) {
                    try {
                        engine.setOnUtteranceProgressListener(progressListener)
                        engine.setSpeechRate(speechRate)
                        engine.setPitch(pitch)
                        val locale = Locale.getDefault()
                        if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                            engine.language = locale
                        } else {
                            engine.language = Locale.SIMPLIFIED_CHINESE
                        }
                        val opts = engine.voices?.mapNotNull { v ->
                            v.name?.let { VoiceOption(it, v.locale?.toLanguageTag() ?: "") }
                        } ?: emptyList()
                        _voices.value = opts
                        applyVoice(engine)
                        _engineLabel.value = try {
                            engine.defaultEngine
                        } catch (e: Exception) {
                            null
                        }
                    } catch (e: Exception) {
                        _ready.value = false
                    }
                }
            }
        } catch (e: Exception) {
            _ready.value = false
            tts = null
        }
    }

    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.5f, 2.5f)
        try {
            tts?.setSpeechRate(speechRate)
        } catch (e: Exception) {
            // 引擎未就绪时忽略，就绪后会重新应用
        }
    }

    fun setPitch(value: Float) {
        pitch = value.coerceIn(0.5f, 2.0f)
        try {
            tts?.setPitch(pitch)
        } catch (e: Exception) {
        }
    }

    fun setVolume(value: Float) {
        volume = value.coerceIn(0f, 1f)
        // TextToSpeech 无 setVolume；音量在 speak() 时通过 KEY_PARAM_VOLUME 传入
    }

    fun setVoice(name: String?) {
        voiceName = name
        tts?.let { applyVoice(it) }
    }

    private fun applyVoice(engine: TextToSpeech) {
        val name = voiceName ?: return
        try {
            val match = engine.voices?.firstOrNull { it.name == name }
            if (match != null) engine.voice = match
        } catch (e: Exception) {
            // 某些引擎 setVoice 会抛异常，保留默认音色
        }
    }

    /** 朗读一句文本；utteranceId 由调用方定义（如 or:12 / preview）。 */
    fun speak(text: String, utteranceId: String, flush: Boolean = true) {
        val engine = tts
        if (engine == null || !_ready.value || text.isEmpty()) return
        try {
            val params = Bundle()
            @Suppress("DEPRECATION")
            params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            @Suppress("DEPRECATION")
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
            engine.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, utteranceId)
        } catch (e: Exception) {
            callback?.onTtsError(utteranceId)
        }
    }

    fun stop() {
        try {
            tts?.stop()
        } catch (e: Exception) {
        }
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (e: Exception) {
        }
        tts = null
        _ready.value = false
    }
}
