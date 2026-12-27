package com.openreader.app.web

import org.jsoup.Jsoup

/** 目录中的一章：标题 + 章节页绝对地址。 */
data class CatalogEntry(val title: String, val url: String)

/**
 * 目录识别：在同一 host 的 <a> 中筛出「第 X 章 / 序章 / 楔子 / 番外」类章节链接，
 * 按 URL 目录前缀分组取最大一组（≥3 条才成立），按标题序号排序并去重。
 */
object CatalogDetector {

    private val CHAPTER_TITLE = Regex(
        "^第\\s*[0-9零一二三四五六七八九十百千万两]+\\s*[章节回卷节话篇].{0,30}$|^(序章|序言|楔子|引子|尾声|后记|番外).{0,20}$"
    )
    private val NUM = Regex("第\\s*([0-9零一二三四五六七八九十百千万两]+)\\s*[章节回卷节话篇]")
    private val CN_DIGITS = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
    private val UNITS = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000)

    fun detect(html: String, pageUrl: String): List<CatalogEntry> {
        if (html.isBlank()) return emptyList()
        val doc = try {
            Jsoup.parse(html, pageUrl)
        } catch (e: Exception) {
            return emptyList()
        }
        val pageHost = UrlPolicy.hostOf(pageUrl)
        if (pageHost.isEmpty()) return emptyList()
        val groups = LinkedHashMap<String, MutableList<Pair<CatalogEntry, Int>>>()

        doc.select("a[href]").forEach { a ->
            val href = a.absUrl("href")
            if (href.isEmpty() || href.startsWith("javascript:", ignoreCase = true)) return@forEach
            if (UrlPolicy.hostOf(href) != pageHost) return@forEach
            val title = a.text().trim().replace(Regex("\\s+"), " ")
            if (title.isEmpty() || title.length > 40 || !CHAPTER_TITLE.matches(title)) return@forEach
            val clean = href.substringBefore('#')
            val prefix = if (clean.contains('/')) clean.substringBeforeLast('/') else clean
            groups.getOrPut(prefix) { ArrayList() }.add(CatalogEntry(title, clean) to chapterNumber(title))
        }

        val best = groups.values.filter { it.size >= 3 }.maxByOrNull { it.size } ?: return emptyList()
        val seen = HashSet<String>()
        return best
            .sortedWith(compareBy({ it.second }, { it.first.title }))
            .map { it.first }
            .filter { seen.add(it.url) }
    }

    /** 从标题取章节序号：第12章 -> 12；第三章 -> 3；序章/楔子 -> 0；无法识别 -> 100000。 */
    fun chapterNumber(title: String): Int {
        val m = NUM.find(title)
        if (m != null) {
            val raw = m.groupValues[1]
            return raw.toIntOrNull() ?: parseChineseNumber(raw)
        }
        val head = title.trim()
        return if (head.startsWith("序") || head.startsWith("楔子") || head.startsWith("引子")) 0 else 100000
    }

    private fun parseChineseNumber(text: String): Int {
        var total = 0
        var section = 0
        var number = 0
        for (ch in text) {
            when {
                ch.isDigit() -> number = number * 10 + (ch - '0')
                ch in CN_DIGITS -> number = CN_DIGITS.getValue(ch)
                ch in UNITS -> {
                    val unit = UNITS.getValue(ch)
                    if (unit == 10000) {
                        section = (section + number) * unit
                        total += section
                        section = 0
                        number = 0
                    } else {
                        if (number == 0) number = 1
                        section += number * unit
                        number = 0
                    }
                }
            }
        }
        return total + section + number
    }
}
