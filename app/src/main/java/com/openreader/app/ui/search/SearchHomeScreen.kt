package com.openreader.app.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openreader.app.data.db.BookEntity
import com.openreader.app.viewmodel.SearchHomeViewModel
import com.openreader.app.web.SearchEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchHomeScreen(
    onOpenUrl: (String) -> Unit,
    onOpenReader: (String) -> Unit,
    onScan: () -> Unit,
    initialQuery: String = "",
    viewModel: SearchHomeViewModel = viewModel()
) {
    val engine by viewModel.engine.collectAsStateWithLifecycle()
    val recent by viewModel.recentSearches.collectAsStateWithLifecycle()
    val continueBooks by viewModel.continueBooks.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("") }
    var initialHandled by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.openUrl.collect { onOpenUrl(it) }
    }
    LaunchedEffect(Unit) {
        viewModel.openReader.collect { onOpenReader(it) }
    }
    LaunchedEffect(initialQuery) {
        if (!initialHandled && initialQuery.isNotBlank()) {
            initialHandled = true
            viewModel.searchKeyword(initialQuery)
        }
    }
    LaunchedEffect(message) {
        val msg = message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val submit: () -> Unit = {
        val text = query.trim()
        if (text.isNotEmpty()) viewModel.submit(text)
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            Text("搜索 · 浏览器阅读", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                "输入书名 / 关键词按引擎搜索；直接输入或粘贴网址、裸域名则直达网页，识别到正文会自动进入阅读模式。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("搜索小说、输入网址") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清空")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() })
                )
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onScan) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "扫码或识别图片中的链接")
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("搜索引擎", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SearchEngine.values().forEach { e ->
                    FilterChip(
                        selected = engine == e,
                        onClick = { viewModel.selectEngine(e) },
                        label = { Text(e.label) }
                    )
                }
            }

            if (continueBooks.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("继续阅读 / 继续听", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    continueBooks.forEach { book ->
                        ContinueCard(
                            book = book,
                            playingThis = playback.bookId == book.id && playback.playing,
                            onOpen = { autoPlay -> viewModel.openBook(book.id, autoPlay) },
                            onToggle = { viewModel.togglePlayFor(book) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最近搜索", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (recent.isNotEmpty()) {
                    TextButton(onClick = onScan) { Text("扫码/识图") }
                }
            }
            if (recent.isEmpty()) {
                Text(
                    "还没有搜索记录。搜过的关键词会出现在这里，点一下即可重新搜索。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                recent.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.searchKeyword(item.title) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            item.title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(onClick = { viewModel.removeRecent(item) }) {
                            Icon(Icons.Default.Close, contentDescription = "删除这条搜索记录")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "提示：书架里的书和网页里保存的书都能听书；播放时退出阅读页也会在通知栏继续朗读。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContinueCard(
    book: BookEntity,
    playingThis: Boolean,
    onOpen: (Boolean) -> Unit,
    onToggle: () -> Unit
) {
    Card(
        onClick = { onOpen(false) },
        modifier = Modifier.width(232.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        book.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        buildString {
                            if (book.author.isNotBlank()) append(book.author).append(" · ")
                            append("第 ${(book.chapterIndex + 1).coerceAtMost(maxOf(book.chapterCount, 1))}/${maxOf(book.chapterCount, 1)} 章")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (playingThis) {
                    IconButton(onClick = onToggle) {
                        Icon(Icons.Default.Pause, contentDescription = "暂停")
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onOpen(false) }) { Text("继续阅读") }
                TextButton(onClick = { onOpen(true) }) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(2.dp))
                    Text(if (playingThis) "回到播放" else "继续听")
                }
            }
        }
    }
}
