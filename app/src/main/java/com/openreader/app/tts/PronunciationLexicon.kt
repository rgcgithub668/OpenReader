package com.openreader.app.tts

/** 发音词典词条：word 为原文词语，replacement 为朗读写法（替换字须为单音常用字）。 */
data class LexiconEntry(
    val word: String,
    val replacement: String,
    val builtin: Boolean = false
)

/**
 * 发音词典：对文本从左到右扫描，每个位置按「最长词条优先」匹配并替换为朗读写法。
 * 例：单于 -> 蝉于、银行 -> 银杭、重庆 -> 崇庆（只影响朗读文本，不改原文）。
 */
class PronunciationLexicon(entries: List<LexiconEntry> = emptyList()) {

    private val map: Map<String, String>
    private val keys: List<String>

    init {
        val filtered = entries
            .filter { it.word.isNotBlank() && it.replacement.isNotBlank() && it.word != it.replacement }
            .associate { it.word to it.replacement }
        map = filtered
        keys = filtered.keys.sortedByDescending { it.length }
    }

    val size: Int get() = keys.size

    fun isNotEmpty(): Boolean = keys.isNotEmpty()

    fun apply(text: String): String {
        if (keys.isEmpty() || text.isEmpty()) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            var matched: String? = null
            for (k in keys) {
                if (text.startsWith(k, i)) {
                    matched = k
                    break
                }
            }
            if (matched != null) {
                sb.append(map.getValue(matched))
                i += matched.length
            } else {
                sb.append(text[i])
                i++
            }
        }
        return sb.toString()
    }

    companion object {
        val EMPTY = PronunciationLexicon(emptyList())

        /** 内置词条：只收多音字在常见词里的固定读法，替换字全部为单音常用字。 */
        val BUILTINS: List<LexiconEntry> = listOf(
            LexiconEntry("单于", "蝉于", true),
            LexiconEntry("行伍", "杭伍", true),
            LexiconEntry("银行", "银杭", true),
            LexiconEntry("音乐", "音月", true),
            LexiconEntry("快乐", "快勒", true),
            LexiconEntry("睡觉", "睡叫", true),
            LexiconEntry("长大", "掌大", true),
            LexiconEntry("角色", "脚色", true),
            LexiconEntry("重新", "崇新", true),
            LexiconEntry("重庆", "崇庆", true),
            LexiconEntry("便宜", "骈宜", true),
            LexiconEntry("朝阳", "招阳", true),
            LexiconEntry("朝霞", "招霞", true),
            LexiconEntry("朝气", "招气", true),
            LexiconEntry("着重", "浊重", true),
            LexiconEntry("着装", "浊装", true),
            LexiconEntry("沉着", "沉浊", true),
            LexiconEntry("的确", "敌确", true),
            LexiconEntry("目的", "目第", true),
            LexiconEntry("传记", "赚记", true),
            LexiconEntry("处理", "楚理", true),
            LexiconEntry("处分", "楚奋", true),
            LexiconEntry("处于", "楚于", true),
            LexiconEntry("处所", "楚所", true),
            LexiconEntry("校正", "叫正", true),
            LexiconEntry("校对", "叫对", true)
        )
    }
}
