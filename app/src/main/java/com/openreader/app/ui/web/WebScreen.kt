package com.openreader.app.ui.web

import android.app.Application
import android.graphics.Bitmap
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openreader.app.viewmodel.WebViewModel
import com.openreader.app.web.UrlPolicy
import kotlinx.coroutines.launch
import org.json.JSONTokener

private const val SCRIPT_GET_HTML =
    "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"

private fun decodeJsString(raw: String?): String? {
    if (raw == null || raw == "null") return null
    return try {
        JSONTokener(raw).nextValue() as? String
    } catch (e: Exception) {
        null
    }
}

/**
 * 内置浏览器：地址栏 + WebView。
 * 页面加载完成后自动取 outerHTML 交给 WebViewModel 做正文提取（搜索页会暂停自动提取），
 * 提取成功即跳转阅读页；底部「阅读模式」按钮可随时手动再试一次。
 */
@Composable
fun WebScreen(
    initialUrl: String,
    onBack: () -> Unit,
    onOpenReader: (String) -> Unit,
    viewModel: WebViewModel = viewModel(
        key = "web-$initialUrl",
        factory = WebViewModel.Factory(LocalContext.current.applicationContext as Application, initialUrl)
    )
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val httpsOnly by viewModel.httpsOnly.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var address by remember { mutableStateOf(initialUrl) }
    var wvRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.openReader.collect { pair -> onOpenReader(pair.first) }
    }
    LaunchedEffect(message) {
        val msg = message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }
    LaunchedEffect(state.url) {
        if (state.url.isNotBlank() && state.url != address) address = state.url
    }

    // 取当前页面 HTML 交给 ViewModel（manual=true 为用户手动点「阅读模式」）
    val extract: (WebView, String, Boolean) -> Unit = remember(viewModel) {
        { view, url, manual ->
            val title = view.title ?: ""
            view.evaluateJavascript(SCRIPT_GET_HTML) { raw ->
                viewModel.onHtml(url, title, decodeJsString(raw), manual)
            }
        }
    }

    val submitAddress: () -> Unit = {
        scope.launch {
            val target = viewModel.resolveAddress(address)
            if (target != null) {
                address = target
                wvRef?.loadUrl(target)
            }
        }
    }

    BackHandler(enabled = canGoBack) {
        if (wvRef?.canGoBack() == true) wvRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                wvRef?.stopLoading()
                wvRef?.destroy()
            } catch (e: Exception) {
                // 忽略销毁异常
            }
            wvRef = null
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { if (wvRef?.canGoBack() == true) wvRef?.goBack() },
                        enabled = canGoBack
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "后退")
                    }
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("输入网址或搜索词") },
                        textStyle = MaterialTheme.typography.bodyMedium,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitAddress() })
                    )
                    IconButton(onClick = { wvRef?.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                }
                if (state.loading) {
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth().height(3.dp)
                    )
                } else {
                    Spacer(Modifier.height(3.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.title.ifBlank {
                            UrlPolicy.hostOf(state.url).ifBlank { "浏览器" }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.extracting) {
                        Text(
                            "正在识别正文…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (state.error != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.error ?: "页面加载失败",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { wvRef?.reload() }) { Text("重试") }
                    }
                }
                HorizontalDivider()
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (state.manualOnly) "当前页面没有自动进入阅读模式，可手动尝试提取正文" else "识别到小说正文会自动进入阅读模式",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val v = wvRef
                            if (v != null && state.url.isNotBlank()) extract(v, state.url, true)
                        },
                        enabled = !state.extracting && state.url.isNotBlank()
                    ) {
                        Text("阅读模式")
                    }
                }
            }
        }
    ) { padding ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(padding),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setGeolocationEnabled(false)
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val target = request?.url?.toString() ?: return false
                            // 只允许 http/https 导航；开启仅 HTTPS 时拦截明文 http；
                            // 同时拦截 file://、content://、javascript:、intent: 等
                            return !UrlPolicy.isAllowed(target, httpsOnly)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            val u = url ?: return
                            address = u
                            canGoBack = view?.canGoBack() == true
                            viewModel.onPageStarted(u)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            val u = url ?: return
                            val v = view ?: return
                            address = u
                            canGoBack = v.canGoBack()
                            viewModel.onPageFinished(u, v.title ?: "")
                            // 给动态渲染的页面留一点时间后再取 HTML 自动识别正文
                            v.postDelayed({
                                try {
                                    if (v.url == u) extract(v, u, false)
                                } catch (e: Exception) {
                                    // WebView 已销毁时忽略
                                }
                            }, 700L)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) {
                                viewModel.onError(error?.description?.toString()?.takeIf { it.isNotBlank() } ?: "页面加载失败")
                            }
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            viewModel.onProgress(newProgress)
                        }

                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            if (!title.isNullOrBlank()) viewModel.onTitle(title)
                        }

                        override fun onPermissionRequest(request: PermissionRequest) {
                            // 小说阅读不需要摄像头/麦克风/定位，一律拒绝网页权限申请
                            request.deny()
                        }
                    }

                    wvRef = this
                }
            },
            update = { view ->
                if (view.url == null && initialUrl.isNotBlank() && UrlPolicy.isAllowed(initialUrl, httpsOnly)) {
                    view.loadUrl(initialUrl)
                }
            }
        )
    }
}
