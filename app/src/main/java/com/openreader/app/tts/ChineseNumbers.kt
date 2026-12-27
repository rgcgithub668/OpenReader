package com.openreader.app.tts

/** 中文数字读法（纯函数，供 TextNormalizer 与单测使用）。 */
object ChineseNumbers {

    private val DIGITS = charArrayOf('零', '一', '二', '三', '四', '五', '六', '七', '八', '九')
    private val UNITS = arrayOf("千", "百", "十", "")
    private val CHUNK_UNITS = arrayOf("", "万", "亿", "万亿")

    /** 逐位读：2026 -> 二零二六。非数字字符原样保留。 */
    fun digitsToChinese(text: String): String {
        val sb = StringBuilder()
        for (ch in text) {
            sb.append(if (ch in '0'..'9') DIGITS[ch - '0'] else ch)
        }
        return sb.toString()
    }

    private fun four(n: Int, leadingOne: Boolean): String {
        val sb = StringBuilder()
        val digits = intArrayOf(n / 1000, n / 100 % 10, n / 10 % 10, n % 10)
        var zeroPending = false
        var started = false
        for (i in 0..3) {
            val d = digits[i]
            if (d == 0) {
                if (started) zeroPending = true
                continue
            }
            if (zeroPending) {
                sb.append('零')
                zeroPending = false
            }
            if (i == 2 && d == 1 && !started && !leadingOne) {
                sb.append('十')
            } else {
                sb.append(DIGITS[d]).append(UNITS[i])
            }
            started = true
        }
        return sb.toString()
    }

    /**
     * 整数读法：1024 -> 一千零二十四，10 -> 十，110 -> 一百一十，10001 -> 一万零一。
     * leadingOne=true 时 10~19 读作「一十X」（用于逢十必须带一的场景）。
     */
    fun intToChinese(value: Long, leadingOne: Boolean = false): String {
        if (value == 0L) return "零"
        if (value < 0) return "负" + intToChinese(-value, leadingOne)
        val groups = ArrayList<Int>()
        var rest = value
        while (rest > 0) {
            groups.add((rest % 10000).toInt())
            rest /= 10000
        }
        val sb = StringBuilder()
        var zeroNeeded = false
        for (i in groups.indices.reversed()) {
            val g = groups[i]
            if (g == 0) {
                if (sb.isNotEmpty()) zeroNeeded = true
                continue
            }
            if (sb.isNotEmpty() && (zeroNeeded || g < 1000)) sb.append('零')
            zeroNeeded = false
            val isTop = i == groups.size - 1
            sb.append(four(g, leadingOne && isTop)).append(CHUNK_UNITS[i])
        }
        return sb.toString().ifEmpty { "零" }
    }

    /** 数字字符串读法：整数、小数、负数、前导零（007 -> 零零七）。无法解析时原样返回。 */
    fun numberToChinese(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return raw
        val negative = s.startsWith("-")
        if (negative) s = s.substring(1)
        s = s.replace(",", "")
        if (s.isEmpty()) return raw
        val dot = s.indexOf('.')
        val intPart = if (dot >= 0) s.substring(0, dot) else s
        val decPart = if (dot >= 0) s.substring(dot + 1) else ""
        val intStr = when {
            intPart.isEmpty() -> "零"
            intPart.length > 1 && intPart.startsWith("0") -> digitsToChinese(intPart)
            intPart == "0" -> "零"
            else -> {
                val v = intPart.toLongOrNull() ?: return raw
                intToChinese(v)
            }
        }
        val decStr = if (decPart.isNotEmpty()) "点" + digitsToChinese(decPart) else ""
        return (if (negative) "负" else "") + intStr + decStr
    }
}
