package com.openreader.app.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

object SourceImport {

    val exampleJson: String = """
        [
          {
            "name": "古腾堡计划(公版书库)",
            "type": "GUTENDEX",
            "url": "https://gutendex.com/books",
            "description": "Project Gutenberg 公版电子书开放 API"
          },
          {
            "name": "Hacker News RSS",
            "type": "RSS",
            "url": "https://hnrss.org/frontpage",
            "description": "RSS 订阅示例(合法公开 feed)"
          }
        ]
    """.trimIndent()

    private val allowedTypes = setOf("OPDS", "RSS", "GUTENDEX")
    private val forbiddenKeys = listOf("rules", "rule", "xpath", "js", "script", "regex", "selector", "scrapeRules", "bookSourceUrl")

    sealed class ImportResult {
        data class Success(val sources: List<BookSource>) : ImportResult()
        data class Failure(val message: String) : ImportResult()
    }

    fun parse(jsonText: String): ImportResult {
        val text = jsonText.trim()
        if (text.isEmpty()) return ImportResult.Failure("JSON 内容为空")
        return try {
            val array: JSONArray = if (text.startsWith("[")) {
                JSONArray(text)
            } else {
                val obj = JSONObject(text)
                if (obj.has("sources")) obj.getJSONArray("sources") else JSONArray().put(obj)
            }
            if (array.length() == 0) return ImportResult.Failure("没有可导入的书源")
            val list = ArrayList<BookSource>()
            val errors = ArrayList<String>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                if (obj == null) {
                    errors.add("第 ${i + 1} 项不是对象")
                    continue
                }
                when (val result = parseOne(obj)) {
                    is ImportResult.Success -> list.addAll(result.sources)
                    is ImportResult.Failure -> errors.add("第 ${i + 1} 项:${result.message}")
                }
            }
            if (list.isEmpty()) {
                ImportResult.Failure(errors.joinToString(";").ifEmpty { "没有可导入的书源" })
            } else {
                ImportResult.Success(list)
            }
        } catch (e: JSONException) {
            ImportResult.Failure("JSON 格式错误:${e.message ?: "无法解析"}")
        }
    }

    private fun parseOne(obj: JSONObject): ImportResult {
        for (key in forbiddenKeys) {
            if (obj.has(key)) {
                return ImportResult.Failure("只支持声明式协议源(OPDS/RSS/GUTENDEX),不支持抓取规则字段 \"$key\"")
            }
        }
        val name = obj.optString("name", "").trim()
        val url = obj.optString("url", "").trim()
        val typeRaw = obj.optString("type", "").trim().uppercase()
        val description = obj.optString("description", "").trim()

        if (name.isEmpty()) return ImportResult.Failure("缺少 name")
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            return ImportResult.Failure("url 必须以 http:// 或 https:// 开头")
        }
        if (!allowedTypes.contains(typeRaw)) {
            return ImportResult.Failure("不支持的 type \"$typeRaw\"(仅支持 OPDS / RSS / GUTENDEX)")
        }
        val type = SourceType.fromValue(typeRaw) ?: return ImportResult.Failure("未知类型")

        return ImportResult.Success(
            listOf(
                BookSource(
                    id = "src-" + UUID.randomUUID().toString(),
                    name = name,
                    type = type,
                    url = url,
                    description = description,
                    enabled = true
                )
            )
        )
    }
}
