package com.openreader.app.ui.cache

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openreader.app.cache.CacheQueueState
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.CacheTaskEntity
import com.openreader.app.data.db.TaskState
import com.openreader.app.viewmodel.CacheViewModel

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CacheScreen(
    onBack: () -> Unit,
    viewModel: CacheViewModel = viewModel()
) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.wifiOnly.collectAsStateWithLifecycle()
    val totalSize by viewModel.totalSize.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        val msg = message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val failedTasks = tasks.filter { it.state == TaskState.FAILED }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("离线缓存") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 占用统计 + 清空
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("缓存占用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Text(formatSize(totalSize), style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "网页书缓存 ${books.size} 本 · 缓存任务记录 ${tasks.size} 条",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showClearConfirm = true },
                                enabled = books.isNotEmpty() || tasks.isNotEmpty() || totalSize > 0L
                            ) { Text("清空全部缓存") }
                        }
                    }
                }
            }

            // 缓存队列
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("缓存队列", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            queueStatusText(queue),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (queue.waitingWifi) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        if (queue.running && !queue.paused) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "排队 ${queue.queued} · 已完成 ${queue.done} · 失败 ${queue.failed}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (queue.paused) {
                                Button(onClick = { viewModel.resume() }) { Text("继续") }
                            } else {
                                OutlinedButton(onClick = { viewModel.pause() }, enabled = queue.running || queue.queued > 0) {
                                    Text("暂停")
                                }
                            }
                            OutlinedButton(onClick = { viewModel.retryAllFailed() }, enabled = queue.failed > 0) {
                                Text("全部重试")
                            }
                            OutlinedButton(onClick = { viewModel.cancelPending() }, enabled = queue.queued > 0) {
                                Text("取消排队")
                            }
                        }
                    }
                }
            }

            // 仅 WiFi 缓存
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("仅 WiFi 下缓存", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "关闭后移动网络也会继续缓存，注意流量消耗",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = wifiOnly, onCheckedChange = { viewModel.setWifiOnly(it) })
                    }
                }
            }

            // 失败任务
            if (failedTasks.isNotEmpty()) {
                item {
                    Text("失败任务", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                }
                items(failedTasks, key = { it.id }) { task ->
                    FailedTaskRow(task = task, onRetry = { viewModel.retry(task.id) })
                }
            }

            // 已缓存的书
            item {
                Text("已缓存的网页书", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            }
            if (books.isEmpty()) {
                item {
                    Text(
                        "还没有缓存的网页书。在浏览器里浏览小说时，正文页面会自动进入阅读模式；进入阅读页后点「缓存全书」或未缓存章节的「加入缓存队列」即可离线缓存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(books, key = { it.id }) { book ->
                    CachedBookRow(
                        book = book,
                        onDeleteCache = { viewModel.deleteCache(book) },
                        onReAdd = { viewModel.reAddToLibrary(book) }
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空全部离线缓存？") },
            text = {
                Text("将删除所有已缓存章节正文（含书源书与网页书），排队中的任务也会取消。书架上的书仍会保留，再次阅读未缓存章节时需要联网获取。")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearAll()
                    showClearConfirm = false
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }
}

private fun queueStatusText(queue: CacheQueueState): String = when {
    queue.waitingWifi -> "正在等待 WiFi 网络（仅 WiFi 缓存已开启）…"
    queue.currentBookId != null && queue.currentBookTitle.isNotBlank() ->
        "正在缓存《${queue.currentBookTitle}》第 ${queue.currentChapterIdx + 1} 章：${queue.currentChapterTitle.ifBlank { "未命名章节" }}"
    queue.paused -> "队列已暂停"
    queue.running -> "队列运行中"
    else -> "队列空闲"
}

@Composable
private fun FailedTaskRow(task: CacheTaskEntity, onRetry: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("第 ${task.chapterIdx + 1} 章", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "失败原因：${task.error ?: "未知"}（已尝试 ${task.attempts} 次）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun CachedBookRow(book: BookEntity, onDeleteCache: () -> Unit, onReAdd: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (book.host.isNotBlank()) append(book.host).append(" · ")
                    append("已缓存 ${book.cachedCount}/${maxOf(book.chapterCount, book.cachedCount)} 章")
                    if (book.inLibrary) append(" · 在书架") else append(" · 不在书架")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDeleteCache) { Text("删除缓存") }
                if (!book.inLibrary) {
                    Button(onClick = onReAdd) { Text("重新加入书架") }
                }
            }
        }
    }
}
