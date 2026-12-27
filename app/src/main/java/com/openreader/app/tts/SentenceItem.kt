package com.openreader.app.tts

/**
 * 朗读用句子：display 是原文（展示 / 高亮 / 复制），spoken 是规范化后的朗读文本（仅 TTS 使用）。
 * spoken 为空串表示该句不值得朗读（纯符号 / 纯 emoji），仍保留在列表中保证句索引稳定。
 */
data class SentenceItem(
    val display: String,
    val spoken: String,
    val paragraph: Int
)
