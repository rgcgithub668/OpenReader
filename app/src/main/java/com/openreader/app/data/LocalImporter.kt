package com.openreader.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.openreader.app.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** 本地 TXT / EPUB 导入（书架 FAB 与「我的 → 导入本地书籍」共用）。 */
object LocalImporter {

    suspend fun import(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val name = queryName(resolver, uri) ?: "本地书籍"
            val mime = resolver.getType(uri).orEmpty()
            val isEpub = name.endsWith(".epub", ignoreCase = true) ||
                mime.equals("application/epub+zip", ignoreCase = true)
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext Result.failure(IllegalStateException("文件为空或无法读取"))
            val format: String
            val chapters: List<Chapter>
            if (isEpub) {
                format = "EPUB"
                chapters = EpubParser.parse(bytes)
            } else {
                format = "TXT"
                chapters = TxtParser.parse(TextDecode.decode(bytes))
            }
            if (chapters.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("文件为空或无法读取"))
            }
            val book = Book(
                id = UUID.randomUUID().toString(),
                title = name.substringBeforeLast('.').ifBlank { "本地书籍" },
                format = format,
                chapters = chapters
            )
            val app = context.applicationContext as com.openreader.app.OpenReaderApp
            app.graph.repo.addLocalBook(book)
            Result.success(book.title)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun queryName(resolver: ContentResolver, uri: Uri): String? {
        return try {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (e: Exception) {
            null
        }
    }
}
