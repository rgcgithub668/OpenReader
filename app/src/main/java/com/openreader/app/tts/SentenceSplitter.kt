package com.openreader.app.tts

/**
 * 句子切分：按段落（换行）分组，段内按 。！？!?… 断句（破折号 / 省略号连写并入当前句），
 * 过长的句子（>100 字）再按逗号 / 分号 / 空格细分。每个句子产出 display 与 spoken。
 */
object SentenceSplitter {

    private val TERMINATORS = setOf('。', '！', '？', '!', '?', '…')
    private val CLOSERS = setOf('”', '’', '」', '』', '"', '\'')

    fun split(
        text: String,
        normalize: (String) -> String = { it },
        maxLen: Int = 100
    ): List<SentenceItem> {
        val out = ArrayList<SentenceItem>()
        if (text.isEmpty()) return out
        val normalizedText = text.replace("\r\n", "\n").replace('\r', '\n')
        var paraIndex = 0
        for (rawPara in normalizedText.split('\n')) {
            val para = rawPara.trim()
            if (para.isEmpty()) continue
            var used = false
            for (sentence in splitParagraph(para)) {
                for (piece in splitLong(sentence, maxLen)) {
                    val display = piece.trim()
                    if (display.isEmpty()) continue
                    out.add(SentenceItem(display, normalize(display), paraIndex))
                    used = true
                }
            }
            if (used) paraIndex++
        }
        return out
    }

    private fun splitParagraph(para: String): List<String> {
        val list = ArrayList<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < para.length) {
            val ch = para[i]
            sb.append(ch)
            if (ch in TERMINATORS) {
                while (i + 1 < para.length && para[i + 1] in TERMINATORS) {
                    i++
                    sb.append(para[i])
                }
                while (i + 1 < para.length && para[i + 1] in CLOSERS) {
                    i++
                    sb.append(para[i])
                }
                val s = sb.toString().trim()
                if (s.isNotEmpty()) list.add(s)
                sb.setLength(0)
            }
            i++
        }
        val tail = sb.toString().trim()
        if (tail.isNotEmpty()) list.add(tail)
        return list
    }

    private fun splitLong(text: String, max: Int): List<String> {
        if (text.length <= max) return listOf(text)
        val parts = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + max, text.length)
            if (end < text.length) {
                val slice = text.substring(start, end)
                val cut = slice.indexOfLast { it == '，' || it == ',' || it == ';' || it == '；' || it == '、' }
                if (cut > max / 3) end = start + cut + 1
            }
            val part = text.substring(start, end).trim()
            if (part.isNotEmpty()) parts.add(part)
            start = end
        }
        return parts
    }
}
