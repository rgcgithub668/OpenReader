package com.openreader.app.data

import android.content.Context
import java.io.File

/**
 * 章节正文文件存储：filesDir/books/{bookId}/{idx}.txt（UTF-8）。
 * 正文不进 SQLite，避免大文本触发 CursorWindow 上限；删缓存即删文件。
 */
class ChapterStore(context: Context) {

    private val root = File(context.filesDir, "books")

    private fun bookDir(bookId: String): File = File(root, safe(bookId))

    private fun safe(bookId: String): String = bookId.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun write(bookId: String, idx: Int, text: String) {
        val dir = bookDir(bookId)
        if (!dir.exists()) dir.mkdirs()
        File(dir, "$idx.txt").writeText(text, Charsets.UTF_8)
    }

    fun read(bookId: String, idx: Int): String? {
        val file = File(bookDir(bookId), "$idx.txt")
        return if (file.exists()) {
            try {
                file.readText(Charsets.UTF_8)
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }
    }

    fun exists(bookId: String, idx: Int): Boolean = File(bookDir(bookId), "$idx.txt").exists()

    fun deleteBook(bookId: String) {
        try {
            bookDir(bookId).deleteRecursively()
        } catch (e: Exception) {
            // 文件已不存在时忽略
        }
    }

    fun sizeOfBook(bookId: String): Long {
        val dir = bookDir(bookId)
        if (!dir.exists()) return 0L
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun totalSize(): Long {
        if (!root.exists()) return 0L
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
