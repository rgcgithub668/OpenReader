package com.openreader.app.web

import java.net.URLEncoder

/** 四个移动版搜索引擎；选中项持久化在 DataStore 的 search_engine。 */
enum class SearchEngine(val id: String, val label: String) {
    BING("bing", "必应"),
    BAIDU("baidu", "百度"),
    QUARK("quark", "夸克"),
    SOGOU("sogou", "搜狗");

    fun buildUrl(query: String): String {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        return when (this) {
            BING -> "https://cn.bing.com/search?q=$q"
            BAIDU -> "https://m.baidu.com/s?word=$q"
            QUARK -> "https://quark.sm.cn/s?q=$q"
            SOGOU -> "https://m.sogou.com/web/searchList.jsp?keyword=$q"
        }
    }

    companion object {
        fun fromId(id: String): SearchEngine = values().firstOrNull { it.id == id } ?: BING

        /** 是否是搜索结果页（这类页面不自动进入阅读模式，也不自动提取正文）。 */
        fun isSearchResultsUrl(url: String): Boolean {
            val host = UrlPolicy.hostOf(url)
            val path = try {
                java.net.URL(url).path.orEmpty()
            } catch (e: Exception) {
                ""
            }
            return when {
                host.endsWith("bing.com") && path.startsWith("/search") -> true
                host.endsWith("baidu.com") && path.startsWith("/s") -> true
                host.endsWith("sm.cn") && path.startsWith("/s") -> true
                host.endsWith("sogou.com") && (path.contains("searchList") || path.startsWith("/web/s")) -> true
                host.endsWith("google.com") && path.startsWith("/search") -> true
                else -> false
            }
        }
    }
}
