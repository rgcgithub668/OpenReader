package com.openreader.app.ui.shelf

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openreader.app.data.db.BookEntity
import com.openreader.app.data.db.Origin
import com.openreader.app.data.db.ShelfDisplay
import com.openreader.app.data.db.ShelfEntity
import com.openreader.app.data.db.ShelfSort
import com.openreader.app.viewmodel.ShelfViewModel
import java.text.Collator
import java.util.Locale

private val COVER_PALETTES = listOf(
    listOf(Color(0xFF5B7DB1), Color(0xFF39527B)),
    listOf(Color(0xFFB97A56), Color(0xFF8A5238)),
    listOf(Color(0xFF6E9E7C), Color(0xFF44705A)),
    listOf(Color(0xFF9B7BB5), Color(0xFF6C5288)),
    listOf(Color(0xFFC9A24B), Color(0xFF97742B)),
    listOf(Color(0xFF5E9AA8), Color(0xFF3B6E7B)),
    listOf(Color(0xFFB56A7A), Color(0xFF8A4858)),
    listOf(Color(0xFF7D8A5C), Color(0xFF57623D))
)

private fun paletteOf(bookId: String): List<Color> =
    COVER_PALETTES[(bookId.hashCode() and Int.MAX_VALUE) % COVER_PALETTES.size]

private fun sortedForAll(books: List<BookEntity>, sort: String): List<BookEntity> = when (sort) {
    ShelfSort.RECENT_ADDED -> books.sortedByDescending { it.addedAt }
    ShelfSort.TITLE -> {
        val collator = Collator.getInstance(Locale.CHINA)
        books.sortedWith { a, b -> collator.compare(a.title, b.title) }
    }
    else -> books.sortedByDescending { it.lastReadAt }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShelfScreen(
    onOpenBook: (String) -> Unit,
    onOpenSources: () -> Unit,
    viewModel: ShelfViewModel = viewModel()
) {
    val shelves by viewModel.shelves.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedShelfId.collectAsStateWithLifecycle()
    val allBooks by viewModel.allBooks.collectAsStateWithLifecycle()
    val currentShelf by viewModel.currentShelf.collectAsStateWithLifecycle()
    val books by viewModel.books.collectAsStateWithLifecycle()
    val playback by viewModel.playback.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) viewModel.importLocal(uri)
    }

    LaunchedEffect(message) {
        val msg = message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val shelf = currentShelf
    var allSort by remember { mutableStateOf(ShelfSort.RECENT_READ) }
    var allDisplay by remember { mutableStateOf(ShelfDisplay.GRID) }
    val effectiveSort = shelf?.sort ?: allSort
    val effectiveDisplay = shelf?.display ?: allDisplay
    val displayBooks = remember(books, shelf, effectiveSort) {
        if (shelf != null) books else sortedForAll(books, effectiveSort)
    }

    var showSortMenu by remember { mutableStateOf(false) }
    var showManage by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var editorTarget by remember { mutableStateOf<ShelfEntity?>(null) }
    var editName by remember { mutableStateOf("") }
    var editType by remember { mutableStateOf(Origin.ALL) }
    var editSort by remember { mutableStateOf(ShelfSort.RECENT_READ) }
    var editDisplay by remember { mutableStateOf(ShelfDisplay.GRID) }
    var editError by remember { mutableStateOf<String?>(null) }

    var removeTarget by remember { mutableStateOf<BookEntity?>(null) }
    var shelvesTarget by remember { mutableStateOf<BookEntity?>(null) }

    val openEditor: (ShelfEntity?) -> Unit = { target ->
        editorTarget = target
        editName = target?.name ?: ""
        editType = target?.type ?: Origin.ALL
        editSort = target?.sort ?: ShelfSort.RECENT_READ
        editDisplay = target?.display ?: ShelfDisplay.GRID
        editError = null
        showEditor = true
    }

    val applySort: (String) -> Unit = { newSort ->
        val sh = shelf
        if (sh == null) {
            allSort = newSort
        } else {
            viewModel.updateShelf(sh, sh.name, sh.type, newSort, sh.display) {}
        }
    }
    val applyDisplay: (String) -> Unit = { newDisplay ->
        val sh = shelf
        if (sh == null) {
            allDisplay = newDisplay
        } else {
            viewModel.updateShelf(sh, sh.name, sh.type, sh.sort, newDisplay) {}
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("书架") },
                actions = {
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Default.Sort, contentDescription = "排序")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            listOf(ShelfSort.RECENT_READ, ShelfSort.RECENT_ADDED, ShelfSort.TITLE).forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(if (s == effectiveSort) "✓ ${ShelfSort.label(s)}" else ShelfSort.label(s)) },
                                    onClick = {
                                        showSortMenu = false
                                        applySort(s)
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = {
                        applyDisplay(if (effectiveDisplay == ShelfDisplay.GRID) ShelfDisplay.LIST else ShelfDisplay.GRID)
                    }) {
                        if (effectiveDisplay == ShelfDisplay.GRID) {
                            Icon(Icons.Default.ViewList, contentDescription = "切换为列表")
                        } else {
                            Icon(Icons.Default.ViewModule, contentDescription = "切换为网格")
                        }
                    }
                    TextButton(onClick = { showManage = true }) { Text("管理") }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                launcher.launch(arrayOf("text/plain", "application/epub+zip", "application/octet-stream", "*/*"))
            }) {
                Icon(Icons.Default.Add, contentDescription = "导入本地 TXT / EPUB")
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // 书架标签栏：全部 + 自定义分组 + 新建
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedId == null,
                    onClick = { viewModel.selectShelf(null) },
                    label = { Text("全部 ${allBooks.size}") }
                )
                shelves.forEach { s ->
                    FilterChip(
                        selected = selectedId == s.id,
                        onClick = { viewModel.selectShelf(s.id) },
                        label = { Text("${s.name} · ${typeShort(s.type)}") }
                    )
                }
                TextButton(onClick = { openEditor(null) }) { Text("+ 新建") }
            }

            if (allBooks.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("书架还是空的", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "可以导入本地 TXT / EPUB，或在浏览器里用搜索、阅读模式把网页小说加入书架。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            launcher.launch(arrayOf("text/plain", "application/epub+zip", "application/octet-stream", "*/*"))
                        }) { Text("导入本地书籍") }
                        OutlinedButton(onClick = onOpenSources) { Text("书源") }
                    }
                }
            } else if (displayBooks.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "「${shelf?.name ?: "当前分组"}」里还没有书；点书籍封面右上角，可把它加入这个分组。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else if (effectiveDisplay == ShelfDisplay.LIST) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(displayBooks, key = { it.id }) { book ->
                        BookListItem(
                            book = book,
                            playing = playback.bookId == book.id && playback.playing,
                            inCustomShelf = shelf != null,
                            onOpen = { onOpenBook(book.id) },
                            onRemoveFromShelf = {
                                val sh = shelf
                                if (sh != null) viewModel.removeFromShelf(sh.id, sh.name, book.id)
                            },
                            onRemoveFromAll = { removeTarget = book },
                            onManageShelves = { shelvesTarget = book }
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 90.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(displayBooks, key = { it.id }) { book ->
                        BookGridItem(
                            book = book,
                            playing = playback.bookId == book.id && playback.playing,
                            inCustomShelf = shelf != null,
                            onOpen = { onOpenBook(book.id) },
                            onRemoveFromShelf = {
                                val sh = shelf
                                if (sh != null) viewModel.removeFromShelf(sh.id, sh.name, book.id)
                            },
                            onRemoveFromAll = { removeTarget = book },
                            onManageShelves = { shelvesTarget = book }
                        )
                    }
                }
            }
        }
    }

    // ---------------- 书架管理 ----------------
    if (showManage) {
        AlertDialog(
            onDismissRequest = { showManage = false },
            title = { Text("书架管理") },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        "「全部」固定存在（所有在架书籍都在这里）。自定义分组可按类型筛选书籍；解散分组不会删书。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    if (shelves.isEmpty()) {
                        Text("还没有自定义分组", style = MaterialTheme.typography.bodyMedium)
                    }
                    shelves.forEach { s ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${typeLabel(s.type)} · ${ShelfSort.label(s.sort)} · ${if (s.display == ShelfDisplay.LIST) "列表" else "网格"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { openEditor(s) }) { Text("编辑") }
                            TextButton(onClick = { viewModel.deleteShelf(s.id) }) { Text("解散") }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { openEditor(null) }, modifier = Modifier.fillMaxWidth()) {
                        Text("新建书架分组")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showManage = false }) { Text("完成") }
            }
        )
    }

    // ---------------- 新建 / 编辑书架 ----------------
    if (showEditor) {
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (editorTarget == null) "新建书架" else "编辑书架") },
            text = {
                Column(modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = {
                            editName = it
                            editError = null
                        },
                        label = { Text("名称（最多 12 个字）") },
                        singleLine = true,
                        isError = editError != null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (editError != null) {
                        Text(editError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("类型：决定能放入哪些书", style = MaterialTheme.typography.bodyMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(Origin.ALL, Origin.LOCAL, Origin.WEB, Origin.SOURCE).forEach { t ->
                            FilterChip(
                                selected = editType == t,
                                onClick = { editType = t },
                                label = { Text(typeLabel(t)) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("默认排序", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ShelfSort.RECENT_READ, ShelfSort.RECENT_ADDED, ShelfSort.TITLE).forEach { s ->
                            FilterChip(
                                selected = editSort == s,
                                onClick = { editSort = s },
                                label = { Text(ShelfSort.label(s)) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("默认显示", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = editDisplay == ShelfDisplay.GRID,
                            onClick = { editDisplay = ShelfDisplay.GRID },
                            label = { Text("网格") }
                        )
                        FilterChip(
                            selected = editDisplay == ShelfDisplay.LIST,
                            onClick = { editDisplay = ShelfDisplay.LIST },
                            label = { Text("列表") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = editorTarget
                    val done: (String) -> Unit = { err ->
                        if (err.isEmpty()) {
                            showEditor = false
                        } else {
                            editError = err
                        }
                    }
                    if (target == null) {
                        viewModel.createShelf(editName, editType, editSort, editDisplay, done)
                    } else {
                        viewModel.updateShelf(target, editName, editType, editSort, editDisplay, done)
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) { Text("取消") }
            }
        )
    }

    // ---------------- 从全部书架移出（按来源确认规则） ----------------
    val removing = removeTarget
    if (removing != null) {
        val isWeb = removing.origin == Origin.WEB
        val isLocal = removing.origin == Origin.LOCAL
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("移出《${removing.title}》") },
            text = {
                Text(
                    when {
                        isWeb -> "这是一本网页书。仅移出会保留已缓存的章节（可在「离线缓存」里重新加入书架）；同时删除缓存则彻底删除本书。"
                        isLocal -> "这是一本本地导入的书。从书架删除会同时删除已保存的全部章节，之后需要重新导入文件。"
                        else -> "这是书源导入的书。从书架删除会同时删除已保存的章节正文。"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                if (isWeb) {
                    Row {
                        TextButton(onClick = {
                            viewModel.removeFromLibrary(removing.id, false)
                            removeTarget = null
                        }) { Text("仅移出，保留缓存") }
                        TextButton(onClick = {
                            viewModel.removeFromLibrary(removing.id, true)
                            removeTarget = null
                        }) { Text("移出并删缓存", color = MaterialTheme.colorScheme.error) }
                    }
                } else if (isLocal) {
                    TextButton(onClick = {
                        viewModel.removeFromLibrary(removing.id, true)
                        removeTarget = null
                    }) { Text("删除本书", color = MaterialTheme.colorScheme.error) }
                } else {
                    TextButton(onClick = {
                        viewModel.removeFromLibrary(removing.id, true)
                        removeTarget = null
                    }) { Text("移出并删除", color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("取消") }
            }
        )
    }

    // ---------------- 管理某本书所属书架 ----------------
    val managing = shelvesTarget
    if (managing != null) {
        ManageShelvesDialog(
            book = managing,
            onLoad = { onDone -> viewModel.compatibleShelvesFor(managing) { onDone(it) } },
            onLoadChecked = { onDone -> viewModel.shelfIdsOf(managing.id) { onDone(it) } },
            onSave = { ids ->
                viewModel.setBookShelves(managing.id, ids)
                shelvesTarget = null
            },
            onDismiss = { shelvesTarget = null }
        )
    }
}

@Composable
private fun ManageShelvesDialog(
    book: BookEntity,
    onLoad: ((List<ShelfEntity>) -> Unit) -> Unit,
    onLoadChecked: ((Set<String>) -> Unit) -> Unit,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var all by remember(book.id) { mutableStateOf<List<ShelfEntity>>(emptyList()) }
    var checked by remember(book.id) { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(book.id) {
        onLoad { all = it }
        onLoadChecked { checked = it }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("管理《${book.title}》所属书架") },
        text = {
            if (all.isEmpty()) {
                Text("还没有与这本书类型匹配的自定义书架；可先在书架页「管理」里新建。")
            } else {
                Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    all.forEach { s ->
                        val isChecked = s.id in checked
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { checked = if (isChecked) checked - s.id else checked + s.id }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { on ->
                                    checked = if (on) checked + s.id else checked - s.id
                                }
                            )
                            Text("${s.name}（${typeShort(s.type)}）", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(checked.toList()) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun typeLabel(type: String): String = when (type) {
    Origin.LOCAL -> "本地书籍"
    Origin.WEB -> "网页书"
    Origin.SOURCE -> "书源书"
    else -> "全部书籍"
}

private fun typeShort(type: String): String = when (type) {
    Origin.LOCAL -> "本地"
    Origin.WEB -> "网页"
    Origin.SOURCE -> "书源"
    else -> "全部"
}

@Composable
private fun BookGridItem(
    book: BookEntity,
    playing: Boolean,
    inCustomShelf: Boolean,
    onOpen: () -> Unit,
    onRemoveFromShelf: () -> Unit,
    onRemoveFromAll: () -> Unit,
    onManageShelves: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val progress = if (book.chapterCount > 0) {
        ((book.chapterIndex + 1).toFloat() / book.chapterCount.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.verticalGradient(paletteOf(book.id)))
                .then(
                    if (playing) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier
                )
                .clickable(onClick = onOpen)
        ) {
            if (playing) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)))
            }
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = book.title,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = book.author,
                        color = Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(Origin.label(book.origin), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "更多操作",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                BookMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    inCustomShelf = inCustomShelf,
                    onRemoveFromShelf = onRemoveFromShelf,
                    onRemoveFromAll = onRemoveFromAll,
                    onManageShelves = onManageShelves
                )
            }
            if (book.cachedCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        "离线 ${book.cachedCount}/${maxOf(book.chapterCount, book.cachedCount)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            if (playing) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text("在听", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (book.chapterCount > 0) {
            Spacer(Modifier.height(2.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "第 ${(book.chapterIndex + 1).coerceAtMost(book.chapterCount)} / ${book.chapterCount} 章",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BookListItem(
    book: BookEntity,
    playing: Boolean,
    inCustomShelf: Boolean,
    onOpen: () -> Unit,
    onRemoveFromShelf: () -> Unit,
    onRemoveFromAll: () -> Unit,
    onManageShelves: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val progress = if (book.chapterCount > 0) {
        ((book.chapterIndex + 1).toFloat() / book.chapterCount.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .clickable(onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 64.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.verticalGradient(paletteOf(book.id))),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = book.title.take(2),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    append(Origin.label(book.origin))
                    if (book.author.isNotBlank()) append(" · ").append(book.author)
                    if (book.chapterCount > 0) append(" · ${book.chapterIndex + 1}/${book.chapterCount} 章")
                    if (book.cachedCount > 0) append(" · 离线 ${book.cachedCount} 章")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (book.chapterCount > 0) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
        if (playing) {
            Spacer(Modifier.width(6.dp))
            Text("在听", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
            }
            BookMenu(
                expanded = menuOpen,
                onDismiss = { menuOpen = false },
                inCustomShelf = inCustomShelf,
                onRemoveFromShelf = onRemoveFromShelf,
                onRemoveFromAll = onRemoveFromAll,
                onManageShelves = onManageShelves
            )
        }
    }
}

@Composable
private fun BookMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    inCustomShelf: Boolean,
    onRemoveFromShelf: () -> Unit,
    onRemoveFromAll: () -> Unit,
    onManageShelves: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (inCustomShelf) {
            DropdownMenuItem(
                text = { Text("从当前分组移出") },
                onClick = {
                    onDismiss()
                    onRemoveFromShelf()
                }
            )
        }
        DropdownMenuItem(
            text = { Text("管理所属书架") },
            onClick = {
                onDismiss()
                onManageShelves()
            }
        )
        DropdownMenuItem(
            text = { Text("从全部书架移出") },
            onClick = {
                onDismiss()
                onRemoveFromAll()
            }
        )
    }
}
