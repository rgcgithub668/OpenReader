package com.openreader.app.web

import java.net.URL

/** 链接白名单：只接受 http / https 网页链接；裸域名补 https。 */
object UrlPolicy {

    private val ZERO_WIDTH = Regex("[\\u200B-\\u200D\\uFEFF]")
    private val DOMAIN = Regex("""^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)+(:\d{1,5})?(/\S*)?$""")
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

    /** 扫码结果 / 相册识别结果 -> 可打开的 https(s) 地址；不是网页链接返回 null。 */
    fun acceptScanned(raw: String): String? {
        val cleaned = ZERO_WIDTH.replace(raw, "").trim()
        if (cleaned.isEmpty() || cleaned.any { it.isWhitespace() }) return null
        val lower = cleaned.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return if (isHttpUrl(cleaned)) cleaned else null
        }
        if (SCHEME.containsMatchIn(cleaned)) return null
        if (!DOMAIN.matches(cleaned)) return null
        val candidate = "https://$cleaned"
        return if (isHttpUrl(candidate)) candidate else null
    }

    fun isHttpUrl(url: String): Boolean {
        val t = url.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return false
        return try {
            val u = URL(t)
            (u.protocol == "http" || u.protocol == "https") && !u.host.isNullOrBlank()
        } catch (e: Exception) {
            false
        }
    }

    /** 按安全设置校验链接：httpsOnly=true 时仅放行 https。 */
    fun isAllowed(url: String, httpsOnly: Boolean): Boolean =
        isHttpUrl(url) && (!httpsOnly || url.trim().startsWith("https://", ignoreCase = true))

    /** 搜索框输入判定：合法的 http(s) 链接或裸域名（如 example.com/1.html）。 */
    fun isUrlOrDomain(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return false
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return isHttpUrl(t)
        if (SCHEME.containsMatchIn(t)) return false
        return DOMAIN.matches(t)
    }

    /** 把用户输入 / 扫码结果规范成可加载的 URL（裸域名补 https://），非法返回 null。 */
    fun normalizeInputUrl(text: String): String? {
        val t = ZERO_WIDTH.replace(text, "").trim()
        return when {
            isHttpUrl(t) -> t
            DOMAIN.matches(t) -> "https://$t"
            else -> null
        }
    }

    /** 主机名（小写、去掉 www. 前缀），解析失败返回空串。 */
    fun hostOf(url: String): String = try {
        val host = URL(url).host?.lowercase().orEmpty()
        host.removePrefix("www.")
    } catch (e: Exception) {
        ""
    }
}
