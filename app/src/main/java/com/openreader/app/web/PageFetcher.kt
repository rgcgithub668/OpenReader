package com.openreader.app.web

import com.openreader.app.data.TextDecode
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 抓取单页 HTML（缓存队列 / 单章联网获取用）：连接 10s、读取 20s、上限 2MB、GBK 自动识别。 */
object PageFetcher {

    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    @Throws(IOException::class)
    fun get(url: String, httpsOnly: Boolean = false): String {
        if (!UrlPolicy.isAllowed(url, httpsOnly)) throw IOException("链接被拦截或无效")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (total + n > MAX_BYTES) {
                        out.write(buf, 0, MAX_BYTES - total)
                        break
                    }
                    out.write(buf, 0, n)
                    total += n
                }
                out.toByteArray()
            }
            return TextDecode.decode(bytes)
        } finally {
            conn.disconnect()
        }
    }
}
