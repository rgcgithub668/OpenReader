package com.openreader.app.data

import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.util.zip.ZipInputStream

object TextDecode {
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        if (utf8.contains('\uFFFD')) {
            return try {
                String(bytes, charset("GBK"))
            } catch (e: Exception) {
                utf8
            }
        }
        return utf8
    }
}

object HtmlUtils {
    private val scriptOrStyle = Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>")
    private val brTag = Regex("(?i)<br\\s*/?>")
    private val blockEnd = Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote)>")
    private val anyTag = Regex("<[^>]+>")
    private val spaces = Regex("[ \\t]+")
    private val manyNewlines = Regex("\\n{3,}")

    fun strip(html: String): String {
        var s = html
        s = scriptOrStyle.replace(s, " ")
        s = brTag.replace(s, "\n")
        s = blockEnd.replace(s, "\n")
        s = anyTag.replace(s, "")
        s = s.replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")
        s = spaces.replace(s, " ")
        s = manyNewlines.replace(s, "\n\n")
        return s.trim()
    }
}

object TxtParser {
    private val chapterRegex = Regex(
        "^\\s*(第[零一二三四五六七八九十百千万0-9]+[章节回卷部篇].{0,30}|[Cc]hapter\\s+\\d+.{0,30}|序章|楔子|番外.{0,10})\\s*$",
        RegexOption.MULTILINE
    )

    fun parse(text: String): List<Chapter> {
        val matches = chapterRegex.findAll(text).toList()
        if (matches.size >= 2) {
            val chapters = ArrayList<Chapter>()
            val firstStart = matches.first().range.first
            if (firstStart > 0) {
                val preface = text.substring(0, firstStart).trim()
                if (preface.isNotEmpty()) chapters.add(Chapter("开篇", preface))
            }
            for (i in matches.indices) {
                val start = matches[i].range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
                val title = matches[i].value.trim()
                val content = text.substring(start, end).trim()
                if (content.isNotEmpty()) chapters.add(Chapter(title, content))
            }
            if (chapters.isNotEmpty()) return chapters
        }
        val chunkSize = 4000
        return text.chunked(chunkSize)
            .mapIndexed { index, s -> Chapter("第 ${index + 1} 段", s.trim()) }
            .filter { it.content.isNotEmpty() }
    }
}

object EpubParser {
    fun parse(bytes: ByteArray): List<Chapter> {
        val entries = HashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        entries[entry.name] = zis.readBytes()
                    }
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }

        val container = entries["META-INF/container.xml"]?.let { String(it, Charsets.UTF_8) } ?: return emptyList()
        val opfPath = Regex("full-path=[\"']([^\"']+)[\"']").find(container)?.groupValues?.getOrNull(1) ?: return emptyList()
        val opf = entries[opfPath]?.let { String(it, Charsets.UTF_8) } ?: return emptyList()

        val manifest = HashMap<String, String>()
        Regex("<item\\b([^>]*)/?>").findAll(opf).forEach { m ->
            val attrs = m.groupValues[1]
            val id = attr(attrs, "id")
            val href = attr(attrs, "href")
            if (id != null && href != null) manifest[id] = href
        }

        val spineIds = Regex("<itemref\\b([^>]*)/?>").findAll(opf)
            .mapNotNull { m -> attr(m.groupValues[1], "idref") }
            .toList()

        val baseDir = if (opfPath.contains('/')) opfPath.substringBeforeLast('/') else ""

        val chapters = ArrayList<Chapter>()
        spineIds.forEachIndexed { index, id ->
            val href = manifest[id] ?: return@forEachIndexed
            val joined = if (baseDir.isEmpty()) href else "$baseDir/$href"
            val path = normalizePath(decodeEntryPath(joined))
            val data = entries[path] ?: entries[joined] ?: return@forEachIndexed
            val html = String(data, Charsets.UTF_8)
            val titleMatch = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)
            val rawTitle = titleMatch?.groupValues?.getOrNull(1)?.let { HtmlUtils.strip(it) }
            val title = if (rawTitle.isNullOrBlank()) "章节 ${index + 1}" else rawTitle
            val bodyMatch = Regex("(?is)<body[^>]*>(.*?)</body>").find(html)
            val body = bodyMatch?.groupValues?.getOrNull(1) ?: html
            val text = HtmlUtils.strip(body)
            if (text.isNotBlank()) chapters.add(Chapter(title, text))
        }
        return chapters
    }

    private fun attr(attrs: String, name: String): String? {
        return Regex("\\b" + name + "\\s*=\\s*[\"']([^\"']+)[\"']").find(attrs)?.groupValues?.getOrNull(1)
    }

    private fun decodeEntryPath(path: String): String {
        return try {
            URLDecoder.decode(path, "UTF-8")
        } catch (e: Exception) {
            path
        }
    }

    private fun normalizePath(path: String): String {
        val out = ArrayList<String>()
        path.split('/').forEach { part ->
            when {
                part.isEmpty() || part == "." -> Unit
                part == ".." -> if (out.isNotEmpty()) out.removeAt(out.size - 1)
                else -> out.add(part)
            }
        }
        return out.joinToString("/")
    }
}
