package com.openreader.app

import android.app.Application
import android.content.Context
import com.openreader.app.cache.CacheManager
import com.openreader.app.data.AppStore
import com.openreader.app.data.CacheTaskRepository
import com.openreader.app.data.ChapterStore
import com.openreader.app.data.HistoryRepository
import com.openreader.app.data.LegacyMigration
import com.openreader.app.data.LexiconRepository
import com.openreader.app.data.LibraryRepository
import com.openreader.app.data.db.AppDatabase
import com.openreader.app.playback.PlaybackEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 进程级依赖图：数据库、仓库、正文文件、缓存队列、播放引擎都挂在这里（单例）。 */
class AppGraph(app: Application) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db: AppDatabase = AppDatabase.build(app)
    val chapterStore = ChapterStore(app)
    val store = AppStore(app)
    val repo = LibraryRepository(db, chapterStore, scope)
    val history = HistoryRepository(db)
    val lexicon = LexiconRepository(db)
    val tasks = CacheTaskRepository(db)
    val cacheManager = CacheManager(app, repo, tasks, store, scope)
    val engine = PlaybackEngine(app, repo, history, lexicon, store, scope)

    /** 首页「继续听」：打开阅读页后自动开始播放的目标书籍 id。 */
    val pendingAutoPlay = MutableStateFlow<String?>(null)

    init {
        scope.launch {
            LegacyMigration.runIfNeeded(store, repo)
            lexicon.seedBuiltins()
            cacheManager.start()
        }
    }
}

val Context.graph: AppGraph
    get() = (applicationContext as OpenReaderApp).graph
