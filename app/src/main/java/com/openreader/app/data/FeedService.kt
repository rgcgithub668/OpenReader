package com.openreader.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

object FeedService {

    suspend fun fetchItems(source: BookSource, query: String = ""): List<SourceItem> = withContext(Dispatchers.IO) {
        when (source.type) {
            SourceType.OPDS -> fetchOpds(source.url)
            SourceType.RSS -> fetchRss(source.url)
            SourceType.GUTENDEX -> fetchGutendex(source.url, query)
        }
    }

    suspend fun loadBook(source: BookSource, item: SourceItem): Book? = withContext(Dispatchers.IO) {
        val inline = item.inlineText
        val url = item.contentUrl
        val (chapters, format) = when {
            inline != null && inline.isNotBlank() -> listOf(Chapter(item.title, inline)) to "TXT"
            url != null && url.isNotBlank() -> {
                val fmt = detectFormat(url, item.format)
                val bytes = httpGetBytes(url)
                when (fmt) {
                    "EPUB" -> EpubParser.parse(bytes) to "EPUB"
                    "HTML" -> listOf(Chapter(item.title, HtmlUtils.strip(TextDecode.decode(bytes)))) to "TXT"
                    else -> TxtParser.parse(TextDecode.decode(bytes)) to "TXT"
                }
            }
            else -> emptyList<Chapter>() to "TXT"
        }
        if (chapters.isEmpty()) {
            null
        } else {
            Book(
                id = UUID.randomUUID().toString(),
                title = item.title.ifBlank { "未命名" },
                author = item.author,
                sourceId = source.id,
                format = format,
                chapters = chapters
            )
        }
    }

    private fun detectFormat(url: String, declared: String): String {
        val lower = url.lowercase()
        return when {
            lower.contains(".epub") || declared.equals("EPUB", ignoreCase = true) -> "EPUB"
            declared.equals("HTML", ignoreCase = true) || lower.contains(".html") || lower.contains(".htm") -> "HTML"
            else -> "TXT"
        }
    }

    private fun httpGetBytes(url: String): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "OpenReader/0.1 (Android; TTS Reader)")
            setRequestProperty("Accept", "*/*")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchText(url: String): String = String(httpGetBytes(url), Charsets.UTF_8)

    private fun parseXml(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        return factory.newDocumentBuilder().parse(xml.byteInputStream(Charsets.UTF_8))
    }

    private fun childElements(el: Element): List<Element> {
        val out = ArrayList<Element>()
        var node = el.firstChild
        while (node != null) {
            if (node is Element) out.add(node)
            node = node.nextSibling
        }
        return out
    }

    private fun localNameOf(el: Element): String = el.nodeName.substringAfterLast(':')

    private fun firstChild(el: Element, vararg names: String): Element? =
        childElements(el).firstOrNull { child ->
            names.any { it.equals(localNameOf(child), ignoreCase = true) }
        }

    private fun textOf(el: Element?): String = el?.textContent?.trim().orEmpty()

    private fun attrOf(el: Element, name: String): String = el.getAttribute(name).trim()

    private fun fetchOpds(url: String): List<SourceItem> {
        val doc = parseXml(fetchText(url))
        val all = doc.getElementsByTagName("*")
        val list = ArrayList<SourceItem>()
        for (i in 0 until all.length) {
            val node = all.item(i)
            if (node !is Element) continue
            if (!localNameOf(node).equals("entry", ignoreCase = true)) continue
            val title = textOf(firstChild(node, "title"))
            if (title.isEmpty()) continue

            val authorEl = firstChild(node, "author")
            val authorName = if (authorEl != null) {
                textOf(firstChild(authorEl, "name")).ifBlank { textOf(authorEl) }
            } else {
                ""
            }
            val summary = textOf(firstChild(node, "summary"))
                .ifBlank { textOf(firstChild(node, "content")) }
            val id = textOf(firstChild(node, "id")).ifBlank { title }

            val links = childElements(node).filter { localNameOf(it).equals("link", ignoreCase = true) }
            var contentUrl = ""
            var fmt = "HTML"
            for (link in links) {
                val rel = attrOf(link, "rel")
                val href = attrOf(link, "href")
                if (href.isBlank()) continue
                if (rel.contains("acquisition")) {
                    contentUrl = href
                    fmt = if (attrOf(link, "type").contains("epub", true) || href.lowercase().contains(".epub")) "EPUB" else "TXT"
                    break
                }
            }
            if (contentUrl.isBlank()) {
                for (link in links) {
                    val href = attrOf(link, "href")
                    if (href.isNotBlank()) {
                        contentUrl = href
                        fmt = "HTML"
                        break
                    }
                }
            }
            list.add(
                SourceItem(
                    id = id,
                    title = title,
                    author = authorName,
                    summary = summary,
                    contentUrl = contentUrl.ifBlank { null },
                    format = fmt
                )
            )
        }
        return list
    }

    private fun fetchRss(url: String): List<SourceItem> {
        val doc = parseXml(fetchText(url))
        val all = doc.getElementsByTagName("*")
        val list = ArrayList<SourceItem>()
        for (i in 0 until all.length) {
            val node = all.item(i)
            if (node !is Element) continue
            val name = localNameOf(node).lowercase()
            if (name != "item" && name != "entry") continue
            val title = textOf(firstChild(node, "title"))
            if (title.isEmpty()) continue

            val linkEl = firstChild(node, "link")
            val link = if (linkEl != null) {
                val href = attrOf(linkEl, "href")
                if (href.isNotEmpty()) href else textOf(linkEl)
            } else {
                ""
            }

            val rawDesc = textOf(firstChild(node, "description"))
                .ifBlank { textOf(firstChild(node, "summary")) }
                .ifBlank { textOf(firstChild(node, "content", "encoded")) }
            val inline = if (rawDesc.isNotBlank()) HtmlUtils.strip(rawDesc) else null
            val useInline = inline != null && inline.isNotBlank()
            val id = textOf(firstChild(node, "guid")).ifBlank {
                textOf(firstChild(node, "id")).ifBlank { link.ifBlank { title } }
            }
            list.add(
                SourceItem(
                    id = id,
                    title = title,
                    summary = (inline ?: "").take(160),
                    contentUrl = if (!useInline && link.isNotBlank()) link else null,
                    format = if (!useInline && link.isNotBlank()) "HTML" else "TXT",
                    inlineText = if (useInline) inline else null
                )
            )
        }
        return list
    }

    private fun fetchGutendex(baseUrl: String, query: String): List<SourceItem> {
        val endpoint = if (query.isBlank()) {
            baseUrl
        } else {
            val sep = if (baseUrl.contains("?")) "&" else "?"
            baseUrl + sep + "search=" + URLEncoder.encode(query, "UTF-8")
        }
        val root = JSONObject(fetchText(endpoint))
        val results = root.optJSONArray("results") ?: return emptyList()
        val list = ArrayList<SourceItem>()
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val id = obj.optInt("id", 0).toString()
            val title = obj.optString("title", "未命名")
            val authorsArr = obj.optJSONArray("authors")
            val author = if (authorsArr != null && authorsArr.length() > 0) {
                authorsArr.optJSONObject(0)?.optString("name", "").orEmpty()
            } else {
                ""
            }
            val formats = obj.optJSONObject("formats")
            var txtUrl = ""
            var epubUrl = ""
            if (formats != null) {
                val keys = formats.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = formats.optString(key, "")
                    if (value.isBlank()) continue
                    if (key.contains("text/plain", ignoreCase = true) && !value.contains(".zip")) {
                        if (txtUrl.isEmpty() || key.contains("utf-8", ignoreCase = true)) txtUrl = value
                    }
                    if (key.contains("epub", ignoreCase = true)) {
                        if (epubUrl.isEmpty()) epubUrl = value
                    }
                }
            }
            val contentUrl = txtUrl.ifBlank { epubUrl }
            val fmt = if (txtUrl.isNotBlank()) "TXT" else "EPUB"
            val subjects = obj.optJSONArray("subjects")
            val summary = if (subjects != null) {
                val count = minOf(subjects.length(), 3)
                (0 until count).joinToString(" / ") { subjects.optString(it, "") }
            } else {
                ""
            }
            list.add(
                SourceItem(
                    id = id,
                    title = title,
                    author = author,
                    summary = summary,
                    contentUrl = contentUrl.ifBlank { null },
                    format = fmt
                )
            )
        }
        return list
    }
}
