package com.openreader.app.tts

/** 朗读规范化三个开关（持久化在 DataStore 的 normalizer_config_json）。 */
data class NormalizeConfig(
    val numberSymbols: Boolean = true,
    val skipGarbage: Boolean = true,
    val fixTypos: Boolean = true
)

/**
 * 朗读规范化：只生成「朗读文本」，不改原文。
 * 顺序固定：清理 -> 日期/年份/章节/版本/时刻 -> 数字/单位/符号 -> 错别字 -> 发音词典 -> 终检。
 */
object TextNormalizer {

    private val ZERO_WIDTH = Regex("[\\u200B-\\u200F\\uFEFF\\u00AD]")
    private val CONTROL = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")
    private val EMOJI = Regex("[\\uD83C-\\uDBFF][\\uDC00-\\uDFFF]|[\\u2600-\\u27BF\\u2B00-\\u2BFF\\uFE0F\\u20E3\\uFFFD\\uE000-\\uF8FF]")
    private val SPACES = Regex("[\\s\\u00A0\\u3000]+")
    private val SPEAKABLE = Regex("[\\u4e00-\\u9fffA-Za-z0-9]")

    private val RE_FULL_DATE = Regex("(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})")
    private val RE_YEAR = Regex("(\\d{4})年")
    private val RE_MONTH = Regex("(\\d{1,2})月")
    private val RE_DAY = Regex("(\\d{1,2})(日|号)")
    private val RE_COLON_TIME = Regex("(\\d{1,2})[:：](\\d{2})")
    private val RE_CN_TIME = Regex("(\\d{1,2})[时点](\\d{1,2})分")
    private val RE_CHAPTER = Regex("第(\\d+)([章节回卷部篇话集])")
    private val RE_VERSION = Regex("\\d+(?:\\.\\d+){2,}")
    private val RE_PERCENT = Regex("(-?\\d+(?:\\.\\d+)?)%")
    private val RE_YUAN = Regex("[¥￥]\\s*(\\d+(?:\\.\\d+)?)")
    private val RE_USD = Regex("\\$\\s*(\\d+(?:\\.\\d+)?)")
    private val RE_UNIT_WORD = Regex("(-?\\d+(?:\\.\\d+)?)\\s*(kg|km|cm|mm|ml|mg|g|l)(?![A-Za-z])", RegexOption.IGNORE_CASE)
    private val RE_UNIT_SYMBOL = Regex("(-?\\d+(?:\\.\\d+)?)\\s*([℃㎡])")
    private val RE_PAUSE = Regex("…{2,}|\\.{3,}|—{2,}|-{2,}|-{3,}")
    private val RE_NUMBER = Regex("-?\\d+(?:,\\d{3})*(?:\\.\\d+)?")
    private val RE_BRACKETS = Regex("[“”‘’「」『』《》〈〉\"'()（）\\[\\]【】]")

    private val TYPO_MAP = listOf(
        "自已" to "自己",
        "按奈" to "按捺",
        "迫不急待" to "迫不及待",
        "再所难免" to "在所难免",
        "一愁莫展" to "一筹莫展",
        "甘败下风" to "甘拜下风",
        "走头无路" to "走投无路",
        "默守成规" to "墨守成规",
        "再接再励" to "再接再厉",
        "变本加利" to "变本加厉",
        "不径而走" to "不胫而走",
        "出奇不意" to "出其不意"
    )

    fun normalize(
        raw: String,
        config: NormalizeConfig,
        lexicon: PronunciationLexicon = PronunciationLexicon.EMPTY
    ): String {
        var s = raw
        // 1. 清理：零宽字符、控制字符；开关打开时再去 emoji / 乱码
        s = ZERO_WIDTH.replace(s, "")
        s = CONTROL.replace(s, " ")
        s = s.replace('\u00A0', ' ').replace('\u3000', ' ')
        if (config.skipGarbage) {
            s = EMOJI.replace(s, "")
        }
        s = SPACES.replace(s, " ").trim()
        if (s.isEmpty()) return ""

        // 2. 数字、单位、符号
        if (config.numberSymbols) {
            s = normalizeNumbers(s)
        }
        // 3. 错别字（保守表）
        if (config.fixTypos) {
            for ((wrong, right) in TYPO_MAP) {
                if (s.contains(wrong)) s = s.replace(wrong, right)
            }
        }
        // 4. 发音词典（最后一步，最长匹配）
        if (lexicon.isNotEmpty()) {
            s = lexicon.apply(s)
        }
        // 5. 终检：没有任何可读字符时返回空串（保留句子，不朗读）
        if (!SPEAKABLE.containsMatchIn(s)) return ""
        return s.trim()
    }

    private fun normalizeNumbers(input: String): String {
        var s = input

        // 完整日期 2026-12-19 / 2026/12/19
        s = RE_FULL_DATE.replace(s) { m ->
            val y = m.groupValues[1]
            val mo = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            val d = m.groupValues[3].toIntOrNull() ?: return@replace m.value
            ChineseNumbers.digitsToChinese(y) + "年" + ChineseNumbers.intToChinese(mo.toLong()) + "月" +
                ChineseNumbers.intToChinese(d.toLong()) + "日"
        }
        // 年份 2026年 -> 二零二六年
        s = RE_YEAR.replace(s) { m -> ChineseNumbers.digitsToChinese(m.groupValues[1]) + "年" }
        // 月份 / 日期
        s = RE_MONTH.replace(s) { m ->
            val v = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            ChineseNumbers.intToChinese(v.toLong()) + "月"
        }
        s = RE_DAY.replace(s) { m ->
            val v = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            ChineseNumbers.intToChinese(v.toLong()) + m.groupValues[2]
        }
        // 时刻 08:30
        s = RE_COLON_TIME.replace(s) { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val min = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            val head = ChineseNumbers.intToChinese(h.toLong()) + "点"
            when {
                min == 0 -> head
                min < 10 -> head + "零" + ChineseNumbers.intToChinese(min.toLong()) + "分"
                else -> head + ChineseNumbers.intToChinese(min.toLong()) + "分"
            }
        }
        // 时刻 8点30分
        s = RE_CN_TIME.replace(s) { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@replace m.value
            val min = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            val head = ChineseNumbers.intToChinese(h.toLong()) + "点"
            if (min == 0) head else if (min < 10) head + "零" + ChineseNumbers.intToChinese(min.toLong()) + "分"
            else head + ChineseNumbers.intToChinese(min.toLong()) + "分"
        }
        // 章节号 第123章
        s = RE_CHAPTER.replace(s) { m ->
            val v = m.groupValues[1].toLongOrNull() ?: return@replace m.value
            "第" + ChineseNumbers.intToChinese(v) + m.groupValues[2]
        }
        // 版本号 / 多级编号 1.2.3 -> 一点二点三
        s = RE_VERSION.replace(s) { m ->
            m.value.split('.').joinToString("点") { ChineseNumbers.digitsToChinese(it) }
        }
        // 百分比
        s = RE_PERCENT.replace(s) { m ->
            "百分之" + ChineseNumbers.numberToChinese(m.groupValues[1])
        }
        // 货币
        s = RE_YUAN.replace(s) { m -> ChineseNumbers.numberToChinese(m.groupValues[1]) + "元" }
        s = RE_USD.replace(s) { m -> ChineseNumbers.numberToChinese(m.groupValues[1]) + "美元" }
        // 带字母的单位（先于普通数字）
        s = RE_UNIT_WORD.replace(s) { m ->
            val num = ChineseNumbers.numberToChinese(m.groupValues[1])
            val unit = when (m.groupValues[2].lowercase()) {
                "kg" -> "千克"
                "km" -> "千米"
                "cm" -> "厘米"
                "mm" -> "毫米"
                "ml" -> "毫升"
                "mg" -> "毫克"
                "g" -> "克"
                "l" -> "升"
                else -> ""
            }
            num + unit
        }
        s = RE_UNIT_SYMBOL.replace(s) { m ->
            val num = ChineseNumbers.numberToChinese(m.groupValues[1])
            val unit = if (m.groupValues[2] == "℃") "摄氏度" else "平方米"
            num + unit
        }
        // 省略号 / 破折号 -> 逗号停顿
        s = RE_PAUSE.replace(s, "，")
        // 剩余普通数字
        s = RE_NUMBER.replace(s) { m -> ChineseNumbers.numberToChinese(m.value) }
        // 引号括号统一去掉
        s = RE_BRACKETS.replace(s, "")
        return s
    }
}
