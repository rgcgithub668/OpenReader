package com.openreader.app.ui.me

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openreader.app.OpenReaderApp
import com.openreader.app.data.LocalImporter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeScreen(
    onOpenHistory: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenCache: () -> Unit,
    onOpenCorrection: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenScan: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val graph = remember(context) { (context.applicationContext as OpenReaderApp).graph }
    val wifiOnly by graph.store.wifiOnlyCache.collectAsStateWithLifecycle(initialValue = true)
    val httpsOnly by graph.store.httpsOnly.collectAsStateWithLifecycle(initialValue = false)

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val result = LocalImporter.import(context, uri)
                val msg = result.fold(
                    onSuccess = { title -> "已导入《$title》，可在书架中查看" },
                    onFailure = { e -> "导入失败：${e.message ?: "未知错误"}" }
                )
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("我的") }) },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionTitle("阅读与内容")
            MeRow(
                icon = Icons.Default.History,
                title = "历史记录",
                subtitle = "浏览、阅读、搜索历史，可单条删除或清空",
                onClick = onOpenHistory
            )
            MeRow(
                icon = Icons.Default.Download,
                title = "离线缓存",
                subtitle = "缓存队列、占用空间、按书删除缓存",
                onClick = onOpenCache
            )
            MeRow(
                icon = Icons.Default.LibraryBooks,
                title = "书源管理",
                subtitle = "导入 OPDS / RSS / 公版书库 / JSON 书源",
                onClick = onOpenSources
            )
            MeRow(
                icon = Icons.Default.FileOpen,
                title = "导入本地书籍",
                subtitle = "支持 TXT（自动编码识别）与 EPUB",
                onClick = {
                    launcher.launch(arrayOf("text/plain", "application/epub+zip", "application/octet-stream", "*/*"))
                }
            )
            MeRow(
                icon = Icons.Default.QrCodeScanner,
                title = "扫码 / 识图打开链接",
                subtitle = "扫二维码或从相册选图识别链接，仅接受 http/https",
                onClick = onOpenScan
            )

            HorizontalDivider()
            SectionTitle("听书")
            MeRow(
                icon = Icons.Default.RecordVoiceOver,
                title = "朗读纠错与发音词典",
                subtitle = "数字 / 单位 / 符号读法、乱码跳过、错别字、多音字词典",
                onClick = onOpenCorrection
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("仅 WiFi 下缓存", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "开启后，离线缓存队列只在 WiFi / 以太网下运行",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = wifiOnly,
                    onCheckedChange = { enabled ->
                        scope.launch { graph.store.setWifiOnlyCache(enabled) }
                    }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("仅允许 HTTPS 访问", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "开启后拦截所有 http 明文网页与抓取，提升传输安全；默认关闭以兼容 http 小说站",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = httpsOnly,
                    onCheckedChange = { enabled ->
                        scope.launch { graph.store.setHttpsOnly(enabled) }
                    }
                )
            }

            HorizontalDivider()
            SectionTitle("其他")
            MeRow(
                icon = Icons.Default.Info,
                title = "关于与合规说明",
                subtitle = "功能说明、权限用途、开源组件与免责声明",
                onClick = onOpenAbout
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
    )
}

@Composable
private fun MeRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
