package com.openreader.app.ui.reader

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openreader.app.data.ReaderSettings
import com.openreader.app.data.db.TaskState
import com.openreader.app.playback.PlaybackState
import com.openreader.app.playback.TimerMode
import com.openreader.app.tts.SentenceItem
import com.openreader.app.tts.VoiceOption
import com.openreader.app.viewmodel.ReaderViewModel
import kotlin.math.roundToInt

/** 分页模式下一页覆盖的句子区间 [start, end)。 */
private data class PageRange(val start: Int, val end: Int)

private fun buildPages(items: List<SentenceItem>): List<PageRange> {
    if (items.isEmpty()) return emptyList()
    val pages = ArrayList<PageRange>()
    var start = 0
    for (i in 1 until items.size) {
        if (items[i].paragraph != items[i - 1].paragraph) {
            pages.add(PageRange(start, i))
            start = i
        }
    }
    pages.add(PageRange(start, items.size))
    return pages
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    bookId: String,
    onBack: () -> Unit,
    viewModel: ReaderViewModel = viewModel(
        key = "reader-$bookId",
        factory = ReaderViewModel.Factory(LocalContext.current.applicationContext as Application, bookId)
    )
) {
    val book by viewModel.book.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val state by viewModel.playback.collectAsStateWithLifecycle()
    val settings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val engineMessage by viewModel.engineMessage.collectAsStateWithLifecycle()
    val cacheMessage by viewModel.cacheMessage.collectAsStateWithLifecycle()
    val uiMessage by viewModel.uiMessage.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()

    LaunchedEffect(bookId) { viewModel.ensureOpen() }

    val colors = ReaderThemes.colors(settings.theme)
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var showChapters by remember { mutableStateOf(false) }
    var showListening by remember { mutableStateOf(false) }
    var showTypography by remember { mutableStateOf(false) }

    LaunchedEffect(engineMessage) {
        val m = engineMessage
        if (m != null) {
            snackbarHostState.showSnackbar(m)
            viewModel.consumeEngineMessage()
        }
    }
    LaunchedEffect(cacheMessage) {
        val m = cacheMessage
        if (m != null) {
            snackbarHostState.showSnackbar(m)
            viewModel.consumeCacheMessage()
        }
    }
    LaunchedEffect(uiMessage) {
        val m = uiMessage
        if (m != null) {
            snackbarHostState.showSnackbar(m)
            viewModel.consumeUiMessage()
        }
    }

    val loaded = book
    if (loaded == null) {
        Column(
            modifier = Modifier.fillMaxSize().background(colors.bg).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text("正在打开书籍，或这本书已被删除", color = colors.secondary, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onBack) { Text("返回", color = colors.text) }
        }
        return
    }

    val active = state.bookId == bookId
    val items = state.items
    val chapterIdx = state.chapterIndex
    val totalChapters = maxOf(loaded.chapterCount, chapters.size, 1)
    val chapter = chapters.firstOrNull { it.idx == chapterIdx }
    val pages = remember(items) { buildPages(items) }

    var pageState by remember(state.bookId, state.chapterIndex) { mutableStateOf(-1) }
    val playingPage = pages.indexOfFirst { state.currentIndex >= it.start && state.currentIndex < it.end }.coerceAtLeast(0)
    val curPage = if (pageState in pages.indices) pageState else playingPage

    // 章节切换 / 正文加载后定位到当前句
    LaunchedEffect(state.bookId, state.chapterIndex, items.size) {
        if (active && items.isNotEmpty()) {
            listState.scrollToItem(state.currentIndex.coerceIn(0, items.lastIndex))
        }
    }
    // 播放中跟随朗读高亮
    LaunchedEffect(state.currentIndex, state.playing) {
        if (active && state.playing && state.currentIndex in items.indices) {
            listState.animateScrollToItem(state.currentIndex)
            if (pages.isNotEmpty()) {
                val p = pages.indexOfFirst { state.currentIndex >= it.start && state.currentIndex < it.end }
                if (p >= 0) pageState = p
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bg)) {
        Scaffold(
            containerColor = colors.bg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.bg,
                        titleContentColor = colors.text,
                        navigationIconContentColor = colors.text,
                        actionIconContentColor = colors.text
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                loaded.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = state.chapterTitle.ifBlank { chapter?.title.orEmpty() }
                            if (sub.isNotBlank()) {
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        TextButton(onClick = { showChapters = true }) {
                            Text("目录", color = colors.text)
                        }
                        TextButton(onClick = { showTypography = true }) {
                            Text("Aa", color = colors.text)
                        }
                        if (!loaded.inLibrary) {
                            IconButton(onClick = { viewModel.addToLibrary() }) {
                                Icon(Icons.Default.LibraryAdd, contentDescription = "加入书架")
                            }
                        }
                        IconButton(onClick = { showListening = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "听书设置")
                        }
                    }
                )
            },
            bottomBar = {
                PlaybackBar(
                    state = state,
                    active = active,
                    colors = colors,
                    onPrevSentence = { viewModel.prevSentence() },
                    onToggle = { viewModel.toggle() },
                    onNextSentence = { viewModel.nextSentence() },
                    onPrevChapter = { viewModel.prevChapter() },
                    onNextChapter = { viewModel.nextChapter() },
                    onOpenChapters = { showChapters = true },
                    onOpenSettings = { showListening = true },
                    onStop = { viewModel.stop() }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        !active || state.loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        !state.chapterCached -> {
                            CacheMissingPanel(
                                modifier = Modifier.fillMaxSize(),
                                chapterTitle = state.chapterTitle.ifBlank { chapter?.title.orEmpty() },
                                hasSource = !chapter?.sourceUrl.isNullOrBlank(),
                                onFetchNow = { viewModel.fetchChapterNow(chapterIdx) },
                                onEnqueue = { viewModel.enqueueChapters(listOf(chapterIdx)) },
                                onCacheWhole = { viewModel.cacheWholeBook() }
                            )
                        }
                        items.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("本章暂无正文", color = colors.secondary)
                            }
                        }
                        settings.pageMode == ReaderSettings.MODE_PAGED -> {
                            PagedReader(
                                state = state,
                                pages = pages,
                                page = curPage,
                                settings = settings,
                                colors = colors,
                                onPageChange = { if (pages.isNotEmpty()) pageState = it.coerceIn(0, pages.lastIndex) },
                                onSentenceClick = { viewModel.jumpToSentence(it) }
                            )
                        }
                        else -> {
                            ScrollReader(
                                state = state,
                                settings = settings,
                                colors = colors,
                                listState = listState,
                                onSentenceClick = { viewModel.jumpToSentence(it) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val sentencePos = if (items.isEmpty()) 0 else state.currentIndex.coerceIn(0, items.lastIndex) + 1
                    Text(
                        text = "第 ${chapterIdx + 1} / $totalChapters 章 · 第 $sentencePos / ${items.size} 句",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondary
                    )
                    Row {
                        TextButton(onClick = { viewModel.prevChapter() }, enabled = chapterIdx > 0) {
                            Text("上一章", color = colors.text)
                        }
                        TextButton(onClick = { viewModel.nextChapter() }, enabled = chapterIdx + 1 < totalChapters) {
                            Text("下一章", color = colors.text)
                        }
                    }
                }
            }
        }

        // 亮度覆盖：0.02–1.0 时压暗整页；跟随系统（-1）时不遮罩
        if (settings.brightness in 0f..1f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = ((1f - settings.brightness) * 0.75f).coerceIn(0f, 0.85f)))
            )
        }
    }

    if (showChapters) {
        AlertDialog(
            onDismissRequest = { showChapters = false },
            title = { Text("目录 · 共 $totalChapters 章") },
            text = {
                if (chapters.isEmpty()) {
                    Text("暂无目录")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        itemsIndexed(chapters, key = { _, c -> c.idx }) { _, ch ->
                            val current = ch.idx == chapterIdx
                            val task = tasks.firstOrNull { it.bookId == bookId && it.chapterIdx == ch.idx }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.selectChapter(ch.idx)
                                        showChapters = false
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${ch.idx + 1}. ${ch.title}",
                                    modifier = Modifier.weight(1f),
                                    color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val badge = when {
                                    ch.cached -> "已缓存"
                                    task?.state == TaskState.QUEUED -> "排队中"
                                    task?.state == TaskState.RUNNING -> "缓存中"
                                    task?.state == TaskState.FAILED -> "缓存失败"
                                    else -> ""
                                }
                                if (badge.isNotEmpty()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (ch.cached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChapters = false }) { Text("关闭") }
            }
        )
    }

    if (showListening) {
        ListeningSettingsDialog(
            state = state,
            onDismiss = { showListening = false },
            onSpeechRate = { viewModel.setSpeechRate(it) },
            onSpeechRateDone = { viewModel.persistSpeechRate() },
            onSpeechPitch = { viewModel.setSpeechPitch(it) },
            onSpeechPitchDone = { viewModel.persistSpeechPitch() },
            onSpeechVolume = { viewModel.setSpeechVolume(it) },
            onSpeechVolumeDone = { viewModel.persistSpeechVolume() },
            onVoice = { viewModel.setVoice(it) },
            onPreviewVoice = { viewModel.previewVoice(it) },
            onPreviewText = { viewModel.previewText("这是一段试听文本，用于确认语速、音高和音色是否合适。") },
            onTimerOff = { viewModel.cancelTimer() },
            onTimerMinutes = { viewModel.setTimerMinutes(it) },
            onTimerChapter = { viewModel.setTimerChapter() }
        )
    }

    if (showTypography) {
        TypographyDialog(
            settings = settings,
            onChange = { viewModel.setReaderSettings(it) },
            onDismiss = { showTypography = false }
        )
    }
}

@Composable
private fun ScrollReader(
    state: PlaybackState,
    settings: ReaderSettings,
    colors: ReaderColors,
    listState: LazyListState,
    onSentenceClick: (Int) -> Unit
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = settings.horizontalPadding.dp, vertical = 10.dp)
    ) {
        itemsIndexed(state.items) { index, item ->
            val gap = if (index > 0 && item.paragraph != state.items[index - 1].paragraph) settings.paragraphSpacing else 0f
            SentenceText(
                index = index,
                item = item,
                highlighted = index == state.currentIndex,
                settings = settings,
                colors = colors,
                gapDp = gap,
                onSentenceClick = onSentenceClick
            )
        }
    }
}

@Composable
private fun PagedReader(
    state: PlaybackState,
    pages: List<PageRange>,
    page: Int,
    settings: ReaderSettings,
    colors: ReaderColors,
    onPageChange: (Int) -> Unit,
    onSentenceClick: (Int) -> Unit
) {
    val range = pages.getOrNull(page)
    val scroll = rememberScrollState()
    LaunchedEffect(page) { scroll.scrollTo(0) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = settings.horizontalPadding.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
            if (range != null) {
                for (i in range.start until range.end) {
                    if (i !in state.items.indices) continue
                    val item = state.items[i]
                    val gap = if (i > range.start && item.paragraph != state.items[i - 1].paragraph) settings.paragraphSpacing else 0f
                    SentenceText(
                        index = i,
                        item = item,
                        highlighted = i == state.currentIndex,
                        settings = settings,
                        colors = colors,
                        gapDp = gap,
                        onSentenceClick = onSentenceClick
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = { onPageChange(page - 1) }, enabled = page > 0) {
                Text("上一页", color = colors.text)
            }
            Text("${page + 1} / ${maxOf(pages.size, 1)}", style = MaterialTheme.typography.bodySmall, color = colors.secondary)
            TextButton(onClick = { onPageChange(page + 1) }, enabled = page < pages.lastIndex) {
                Text("下一页", color = colors.text)
            }
        }
    }
}

@Composable
private fun SentenceText(
    index: Int,
    item: SentenceItem,
    highlighted: Boolean,
    settings: ReaderSettings,
    colors: ReaderColors,
    gapDp: Float,
    onSentenceClick: (Int) -> Unit
) {
    val base = Modifier
        .fillMaxWidth()
        .clickable { onSentenceClick(index) }
        .then(if (gapDp > 0f) Modifier.padding(top = gapDp.dp) else Modifier)
    val decorated = if (highlighted) {
        base
            .background(colors.highlight, RoundedCornerShape(6.dp))
            .padding(horizontal = 4.dp, vertical = 3.dp)
    } else {
        base.padding(vertical = 3.dp)
    }
    Text(
        text = item.display.ifBlank { "…" },
        modifier = decorated,
        color = colors.text,
        fontFamily = ReaderThemes.fontFamily(settings.fontFamily),
        fontSize = settings.fontSize.sp,
        lineHeight = (settings.fontSize * settings.lineHeight).sp,
        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal
    )
}

@Composable
private fun CacheMissingPanel(
    modifier: Modifier,
    chapterTitle: String,
    hasSource: Boolean,
    onFetchNow: () -> Unit,
    onEnqueue: () -> Unit,
    onCacheWhole: () -> Unit
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(chapterTitle.ifBlank { "本章" }, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (hasSource) {
            Text(
                "本章还没有缓存到本地，联网获取后即可阅读和听书。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Button(onClick = onFetchNow) { Text("联网获取本章") }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onEnqueue) { Text("加入缓存队列") }
                OutlinedButton(onClick = onCacheWhole) { Text("缓存全书") }
            }
        } else {
            Text(
                "本章暂无正文",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListeningSettingsDialog(
    state: PlaybackState,
    onDismiss: () -> Unit,
    onSpeechRate: (Float) -> Unit,
    onSpeechRateDone: () -> Unit,
    onSpeechPitch: (Float) -> Unit,
    onSpeechPitchDone: () -> Unit,
    onSpeechVolume: (Float) -> Unit,
    onSpeechVolumeDone: () -> Unit,
    onVoice: (String?) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onPreviewText: () -> Unit,
    onTimerOff: () -> Unit,
    onTimerMinutes: (Int) -> Unit,
    onTimerChapter: () -> Unit
) {
    var pickedMinutes by remember { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("听书设置") },
        text = {
            Column(modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "朗读引擎：${state.engineLabel ?: "初始化中"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!state.ready) {
                    Text(
                        "系统语音引擎初始化中，稍候再试…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(Modifier.height(8.dp))

                Text("语速：${"%.2f".format(state.speechRate)} 倍", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.speechRate.coerceIn(0.5f, 2.0f),
                    onValueChange = onSpeechRate,
                    valueRange = 0.5f..2.0f,
                    steps = 14,
                    onValueChangeFinished = onSpeechRateDone
                )

                Text("音高：${"%.2f".format(state.speechPitch)}", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.speechPitch.coerceIn(0.5f, 2.0f),
                    onValueChange = onSpeechPitch,
                    valueRange = 0.5f..2.0f,
                    steps = 14,
                    onValueChangeFinished = onSpeechPitchDone
                )

                Text("音量：${(state.speechVolume * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.speechVolume.coerceIn(0f, 1f),
                    onValueChange = onSpeechVolume,
                    valueRange = 0f..1f,
                    onValueChangeFinished = onSpeechVolumeDone
                )

                Spacer(Modifier.height(6.dp))
                Text("音色", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                VoicePicker(
                    voices = state.voices,
                    selectedName = state.voiceName,
                    onVoice = onVoice,
                    onPreviewVoice = onPreviewVoice
                )
                TextButton(onClick = onPreviewText, enabled = state.ready) {
                    Text("试听当前设置的一句")
                }

                Spacer(Modifier.height(6.dp))
                Text("定时停止", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.timerMode == TimerMode.OFF,
                        onClick = {
                            pickedMinutes = null
                            onTimerOff()
                        },
                        label = { Text("关") }
                    )
                    listOf(15, 30, 60).forEach { minutes ->
                        FilterChip(
                            selected = state.timerMode == TimerMode.MINUTES && pickedMinutes == minutes,
                            onClick = {
                                pickedMinutes = minutes
                                onTimerMinutes(minutes)
                            },
                            label = { Text("${minutes} 分") }
                        )
                    }
                    FilterChip(
                        selected = state.timerMode == TimerMode.CHAPTER,
                        onClick = {
                            pickedMinutes = null
                            onTimerChapter()
                        },
                        label = { Text("播完本章") }
                    )
                }
                val timerTip = when (state.timerMode) {
                    TimerMode.MINUTES -> {
                        val totalSec = (state.timerRemainingMs / 1000).coerceAtLeast(0)
                        "将在 ${totalSec / 60} 分 ${totalSec % 60} 秒后暂停"
                    }
                    TimerMode.CHAPTER -> "当前章朗读完毕后停止"
                    else -> "未开启定时"
                }
                Text(timerTip, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

@Composable
private fun VoicePicker(
    voices: List<VoiceOption>,
    selectedName: String?,
    onVoice: (String?) -> Unit,
    onPreviewVoice: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val label = when {
        voices.isEmpty() -> "暂无可用音色"
        selectedName == null -> "默认音色"
        else -> voices.firstOrNull { it.name == selectedName }?.let { "${it.name} (${it.locale})" } ?: selectedName
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) {
            OutlinedButton(
                onClick = { if (voices.isNotEmpty()) expanded = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text("默认音色") },
                    onClick = {
                        expanded = false
                        onVoice(null)
                    }
                )
                voices.forEach { v ->
                    DropdownMenuItem(
                        text = { Text("${v.name} (${v.locale})") },
                        onClick = {
                            expanded = false
                            onVoice(v.name)
                        }
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = {
                val target = selectedName ?: voices.firstOrNull()?.name
                if (target != null) onPreviewVoice(target)
            },
            enabled = voices.isNotEmpty()
        ) { Text("试听音色") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypographyDialog(
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("阅读排版") },
        text = {
            Column(modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text("字号：${settings.fontSize.roundToInt()} sp", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.fontSize.coerceIn(14f, 28f),
                    onValueChange = { onChange(settings.copy(fontSize = it)) },
                    valueRange = 14f..28f,
                    steps = 13
                )

                Text("行距：${"%.1f".format(settings.lineHeight)} 倍", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.lineHeight.coerceIn(1.4f, 2.2f),
                    onValueChange = { onChange(settings.copy(lineHeight = it)) },
                    valueRange = 1.4f..2.2f
                )

                Text("段间距：${settings.paragraphSpacing.roundToInt()} dp", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.paragraphSpacing.coerceIn(0f, 24f),
                    onValueChange = { onChange(settings.copy(paragraphSpacing = it)) },
                    valueRange = 0f..24f
                )

                Text("页边距：${settings.horizontalPadding.roundToInt()} dp", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.horizontalPadding.coerceIn(8f, 32f),
                    onValueChange = { onChange(settings.copy(horizontalPadding = it)) },
                    valueRange = 8f..32f
                )

                Spacer(Modifier.height(6.dp))
                Text("字体", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ReaderSettings.FONT_DEFAULT, ReaderSettings.FONT_SERIF, ReaderSettings.FONT_SANS).forEach { f ->
                        FilterChip(
                            selected = settings.fontFamily == f,
                            onClick = { onChange(settings.copy(fontFamily = f)) },
                            label = { Text(ReaderThemes.fontLabel(f)) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("主题", style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ReaderSettings.THEME_PAPER,
                        ReaderSettings.THEME_PARCHMENT,
                        ReaderSettings.THEME_GREEN,
                        ReaderSettings.THEME_NIGHT
                    ).forEach { t ->
                        FilterChip(
                            selected = settings.theme == t,
                            onClick = { onChange(settings.copy(theme = t)) },
                            label = { Text(ReaderThemes.themeLabel(t)) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text("翻页方式", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.pageMode == ReaderSettings.MODE_SCROLL,
                        onClick = { onChange(settings.copy(pageMode = ReaderSettings.MODE_SCROLL)) },
                        label = { Text("滚动") }
                    )
                    FilterChip(
                        selected = settings.pageMode == ReaderSettings.MODE_PAGED,
                        onClick = { onChange(settings.copy(pageMode = ReaderSettings.MODE_PAGED)) },
                        label = { Text("翻页（按段落）") }
                    )
                }

                Spacer(Modifier.height(6.dp))
                val brightnessLabel = if (settings.brightness < 0f) "跟随系统" else "${(settings.brightness * 100).roundToInt()}%"
                Text("亮度：$brightnessLabel", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = if (settings.brightness < 0f) 1f else settings.brightness,
                    onValueChange = { onChange(settings.copy(brightness = it.coerceIn(0.05f, 1f))) },
                    valueRange = 0.05f..1f
                )
                if (settings.brightness >= 0f) {
                    TextButton(onClick = { onChange(settings.copy(brightness = -1f)) }) {
                        Text("亮度跟随系统")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}
