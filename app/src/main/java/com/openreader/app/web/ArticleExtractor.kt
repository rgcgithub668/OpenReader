package com.openreader.app.web

import com.openreader.app.data.Book
import com.openreader.app.data.Chapter
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.UUID

/**
 * 阅读模式提取结果：一篇文章 = 一个章节。
 */
data class ExtractedArticle(
    val title: String,
    val site: String,
    val url: String,
    val paragraphs: List<String>
) {
    val text: String
        get() = paragraphs.joinToString("\n")

    /** 转成书架里的 Book（格式标记为 WEB），同一 URL 生成的 id 固定，重复加入会自动去重。 */
    fun toBook(): Book {
        val id = UUID.nameUUIDFromBytes(url.toByteArray(Charsets.UTF_8)).toString()
        return Book(
            id = id,
            title = title,
            author = site,
            format = "WEB",
            chapters = listOf(Chapter(title = "正文", content = text))
        )
    }
}

/**
 * 网页正文提取器（单页阅读模式，算法思路参考 Readability）：
 * 1. 删除脚本/样式/导航/页脚/广告位等非正文节点；
 * 2. 给段落打分（文本长度 + 标点密度 + class/id 正负权重），分数向上累加到父级；
 * 3. 取分数最高的块作为正文容器，抽取段落并按规则清洗；
 * 4. 文本太短（如搜索结果页、导航页）判定提取失败，交给界面留在原网页。
 */
object ArticleExtractor {

    private const val MIN_TEXT_LENGTH = 140
    private const val MIN_MANUAL_LENGTH = 20

    private val negativeRe = Regex(
        "(comment|footer|sidebar|side-bar|advert|advertisement|\\bads?\\b|banner|menu|nav|navbar|recommend|related|share|copyright|toolbar|breadcrumb|pagination|pager|login|signup|popup|dialog|reward|subscribe|hot-list|rank|catalog|bookmark|qrcode|download|search)",
        RegexOption.IGNORE_CASE
    )
    private val positiveRe = Regex(
        "(article|content|entry|main|post|text|chapter|read|novel|story|detail|正文|内容|章节|文章)",
        RegexOption.IGNORE_CASE
    )
    private const val CLEANUP_SELECTOR =
        "script, style, noscript, iframe, nav, header, footer, aside, form, button, input, select, textarea, svg, canvas, template, ins"
    private val NOISE_LINE_RE = Regex(
        "(广告|点击下载|下载客户端|请记住本站|最新网址|无弹窗|加入书签|投推荐票|推荐票|月票|上一章|下一章|返回书页|本章未完|点击下一页|继续阅读|手机用户请|章节错误|点此举报|收藏本站|天才一秒)"
    )
    private val PAGE_NUMBER_RE = Regex("^[\\d\\s第页/共]+$")

    fun extract(html: String, url: String, manual: Boolean = false): ExtractedArticle? {
        if (html.isBlank()) return null
        val doc: Document = try {
            Jsoup.parse(html, url)
        } catch (e: Exception) {
            return null
        }
        val site = UrlPolicy.hostOf(url)

        try {
            doc.select(CLEANUP_SELECTOR).remove()
        } catch (e: Exception) {
            // 清理失败不影响后续打分
        }
        val title = extractTitle(doc)

        val scores = HashMap<Element, Double>()

        fun addScore(el: Element, amount: Double) {
            var node: Element? = el
            var depth = 0
            while (node != null && depth < 3) {
                val weight = if (depth == 0) 1.0 else 1.0 / (depth + 1)
                scores[node] = (scores[node] ?: 0.0) + amount * weight
                node = node.parent()
                depth++
            }
        }

        // 第一类：标准段落标签
        for (el in doc.select("p, pre, blockquote, li, td, h2, h3")) {
            val text = el.text().trim()
            if (text.length < 15) continue
            if (linkDensity(el) > 0.6) continue
            var score = 1.0 + text.length / 60.0
            score += text.count { it == '，' || it == ',' || it == '。' || it == '.' || it == '！' || it == '？' } * 0.4
            addScore(el, score)
        }

        // 第二类：直接承载文本的容器（很多小说站用 <div> + <br> 排版，没有 <p>）
        for (el in doc.select("div, section, article, main, td")) {
            if (el.select("p, pre, blockquote").isNotEmpty()) continue
            val total = el.text().trim()
            if (total.length < 40) continue
            if (linkDensity(el) > 0.5) continue
            var score = 1.0 + total.length / 100.0
            val marker = el.className() + " " + el.id()
            if (positiveRe.containsMatchIn(marker)) score *= 2.0
            if (negativeRe.containsMatchIn(marker)) score *= 0.15
            scores[el] = (scores[el] ?: 0.0) + score
        }

        var best = scores.maxByOrNull { it.value }?.key
        if (best == null && manual) {
            best = doc.selectFirst("article, main, #content, .content, .chapter, #chapter") ?: doc.body()
        }
        if (best == null) return null

        var paragraphs = paragraphsOf(best)
        var totalLength = paragraphs.sumOf { it.length }

        // 首次提取不足阈值时，退回整页 body 再试一次（短文章 / 目录页手动模式）
        if (totalLength < (if (manual) MIN_MANUAL_LENGTH else MIN_TEXT_LENGTH)) {
            val body = doc.body()
            if (body != null && body !== best) {
                val alt = paragraphsOf(body)
                val altLen = alt.sumOf { it.length }
                if (altLen > totalLength && (manual || linkDensity(body) < 0.5)) {
                    paragraphs = alt
                    totalLength = altLen
                }
            }
        }

        val threshold = if (manual) MIN_MANUAL_LENGTH else MIN_TEXT_LENGTH
        if (totalLength < threshold || paragraphs.isEmpty()) return null

        return ExtractedArticle(title = title, site = site, url = url, paragraphs = paragraphs)
    }

    /** 轻量判定：页面文本量够大且链接密度低，才值得自动尝试阅读模式。 */
    fun isProbablyArticle(html: String, url: String): Boolean {
        if (html.isBlank()) return false
        return try {
            val doc = Jsoup.parse(html, url)
            doc.select(CLEANUP_SELECTOR).remove()
            val body = doc.body() ?: return false
            val text = body.text().trim()
            text.length >= MIN_TEXT_LENGTH && linkDensity(body) < 0.5
        } catch (e: Exception) {
            false
        }
    }

    private fun paragraphsOf(container: Element): List<String> {
        val raw: List<String> = try {
            val pNodes = container.select("p").map { it.text().trim() }.filter { it.isNotEmpty() }
            if (pNodes.size >= 2) {
                pNodes
            } else {
                container.wholeText().split(Regex("\\r?\\n+")).map { it.trim() }
            }
        } catch (e: Exception) {
            emptyList()
        }
        val out = ArrayList<String>()
        for (line in raw) {
            val s = line.trim()
            if (s.length < 2) continue
            if (s.length <= 40 && NOISE_LINE_RE.containsMatchIn(s)) continue
            if (s.length <= 12 && PAGE_NUMBER_RE.matches(s)) continue
            if (out.isNotEmpty() && out.last() == s) continue // 相邻重复段落去重
            out.add(s)
        }
        return out
    }

    private fun linkDensity(el: Element): Double {
        val textLength = el.text().trim().length
        if (textLength == 0) return 1.0
        val linkLength = el.select("a").sumOf { it.text().trim().length }
        return linkLength.toDouble() / textLength
    }

    private fun extractTitle(doc: Document): String {
        val og = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
        if (og.isNotEmpty()) return cleanTitle(og)
        val h1 = doc.selectFirst("h1")?.text()?.trim().orEmpty()
        if (h1.isNotEmpty() && h1.length <= 60) return cleanTitle(h1)
        val pageTitle = doc.title().trim()
        return cleanTitle(pageTitle).ifEmpty { "网页文章" }
    }

    /** 去掉站点后缀：`书名_起点中文网` / `章节 - 某某小说网` / `标题 | 站点`。 */
    fun cleanTitle(raw: String): String {
        var t = raw.trim()
        val seps = charArrayOf('_', '|', '—')
        val idx = t.indexOfLast { it in seps }
        if (idx > 1 && t.length - idx <= 20) t = t.substring(0, idx).trim()
        val dash = t.lastIndexOf(" - ")
        if (dash > 1 && t.length - dash <= 22) t = t.substring(0, dash).trim()
        return t
    }
}
