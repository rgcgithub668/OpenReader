package com.openreader.app.data

import com.openreader.app.data.db.AppDatabase
import com.openreader.app.data.db.CacheTaskEntity
import com.openreader.app.data.db.TaskState
import kotlinx.coroutines.flow.Flow

/** 缓存任务表访问（状态机：QUEUED -> RUNNING -> DONE / FAILED）。 */
class CacheTaskRepository(db: AppDatabase) {

    private val dao = db.cacheTaskDao()

    fun observeAll(): Flow<List<CacheTaskEntity>> = dao.observeAll()

    suspend fun getAll(): List<CacheTaskEntity> = dao.getAll()

    suspend fun nextQueued(): CacheTaskEntity? = dao.nextQueued()

    suspend fun find(bookId: String, chapterIdx: Int): CacheTaskEntity? = dao.find(bookId, chapterIdx)

    suspend fun enqueue(bookId: String, chapterIndices: List<Int>) {
        val now = System.currentTimeMillis()
        chapterIndices.distinct().forEach { idx ->
            val existing = dao.find(bookId, idx)
            when {
                existing == null -> dao.upsert(
                    CacheTaskEntity(bookId = bookId, chapterIdx = idx, state = TaskState.QUEUED, updatedAt = now)
                )
                existing.state == TaskState.FAILED -> dao.updateState(existing.id, TaskState.QUEUED, 0, null, now)
                // QUEUED / RUNNING / DONE 不重复入队
            }
        }
    }

    suspend fun setState(id: Long, state: String, attempts: Int, error: String?) {
        dao.updateState(id, state, attempts, error, System.currentTimeMillis())
    }

    suspend fun resetRunningToQueued() = dao.resetRunning()

    suspend fun requeueFailed(id: Long) = dao.requeueFailed(id)

    suspend fun requeueAllFailed() = dao.requeueAllFailed()

    suspend fun cancelPending() = dao.deletePending()

    suspend fun deleteByBook(bookId: String) = dao.deleteByBook(bookId)
}
