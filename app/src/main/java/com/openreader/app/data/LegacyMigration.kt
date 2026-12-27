package com.openreader.app.data

import com.openreader.app.data.db.Origin
import org.json.JSONArray
import org.json.JSONObject

/**
 * 旧版本把整本书（含全文章节）存在 DataStore 的 library_json 里。
 * 升级后第一次启动时把旧数据搬到 Room + 正文文件，成功后删除旧键并标记 migrated_v1，幂等。
 */
object LegacyMigration {

    suspend fun runIfNeeded(store: AppStore, repo: LibraryRepository) {
        if (store.isMigrated()) return
        val json = store.legacyLibraryJson()
        if (!json.isNullOrBlank()) {
            parseLegacyBooks(json).forEach { legacy ->
                val origin = when {
                    legacy.sourceId != null -> Origin.SOURCE
                    legacy.format == "WEB" -> Origin.WEB
                    else -> Origin.LOCAL
                }
                repo.importLegacyBook(legacy, origin)
            }
        }
        store.setMigrated()
    }

    fun parseLegacyBooks(json: String): List<Book> {
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i -> parseBook(arr.optJSONObject(i)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun parseBook(obj: JSONObject?): Book? {
        if (obj == null) return null
        val chaptersArr = obj.optJSONArray("chapters") ?: JSONArray()
        val chapters = (0 until chaptersArr.length()).mapNotNull { i ->
            val c = chaptersArr.optJSONObject(i) ?: return@mapNotNull null
            Chapter(
                title = c.optString("title", "未命名章节"),
                content = c.optString("content", "")
            )
        }
        val id = obj.optString("id", "")
        if (id.isEmpty()) return null
        return Book(
            id = id,
            title = obj.optString("title", "未命名"),
            author = obj.optString("author", ""),
            sourceId = if (obj.isNull("sourceId")) null else obj.optString("sourceId", "").ifEmpty { null },
            format = obj.optString("format", "TXT"),
            chapters = chapters,
            addedAt = obj.optLong("addedAt", 0L)
        )
    }
}
