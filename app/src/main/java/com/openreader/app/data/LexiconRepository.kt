package com.openreader.app.data

import com.openreader.app.data.db.AppDatabase
import com.openreader.app.data.db.LexiconEntity
import com.openreader.app.tts.LexiconEntry
import com.openreader.app.tts.PronunciationLexicon
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 发音词典仓库：首次启动种入内置词条；用户可增删改自定义词条，内置词条不可删。 */
class LexiconRepository(db: AppDatabase) {

    private val dao = db.lexiconDao()

    fun observeAll(): Flow<List<LexiconEntry>> = dao.observeAll().map { list ->
        list.map { LexiconEntry(it.word, it.replacement, it.builtin) }
    }

    suspend fun allEntities(): List<LexiconEntity> = dao.getAll()

    suspend fun allEntries(): List<LexiconEntry> = dao.getAll().map { LexiconEntry(it.word, it.replacement, it.builtin) }

    suspend fun seedBuiltins() {
        if (dao.count() == 0) {
            PronunciationLexicon.BUILTINS.forEach { e ->
                dao.upsert(LexiconEntity(word = e.word, replacement = e.replacement, builtin = true))
            }
        }
    }

    suspend fun upsertCustom(word: String, replacement: String) {
        val w = word.trim()
        val r = replacement.trim()
        if (w.isEmpty() || r.isEmpty()) return
        dao.upsert(LexiconEntity(word = w, replacement = r, builtin = false))
    }

    suspend fun deleteCustom(word: String) = dao.deleteCustom(word)

    suspend fun find(word: String): LexiconEntity? = dao.find(word)
}
