package com.openreader.app.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.openreader.app.web.UrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 实时条码分析器：识别到内容后先经 UrlPolicy 校验，合法网址触发 onUrl；非法内容节流提示。 */
private class BarcodeAnalyzer(
    private val onUrl: (String) -> Unit,
    private val onInvalid: (String) -> Unit
) : ImageAnalysis.Analyzer {

    private val scanner = BarcodeScanning.getClient()
    @Volatile
    private var handled = false
    private var lastInvalidAt = 0L

    fun reset() {
        handled = false
        lastInvalidAt = 0L
    }

    fun close() {
        try {
            scanner.close()
        } catch (e: Exception) {
            // 忽略
        }
    }

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (handled) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { barcodes ->
                if (handled) return@addOnSuccessListener
                val raw = barcodes.firstNotNullOfOrNull { it.rawValue } ?: return@addOnSuccessListener
                val url = UrlPolicy.acceptScanned(raw)
                if (url != null) {
                    handled = true
                    onUrl(url)
                } else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastInvalidAt > 2500L) {
                        lastInvalidAt = now
                        onInvalid(raw)
                    }
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var message by remember { mutableStateOf<String?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (!granted) message = "未授予相机权限，可改用相册选图识别"
    }

    val analyzer = remember {
        BarcodeAnalyzer(
            onUrl = { url -> onOpenUrl(url) },
            onInvalid = { raw -> message = "识别到的内容不是可用网址：${raw.take(32)}" }
        )
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(message) {
        val msg = message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            message = null
        }
    }
    DisposableEffect(Unit) {
        onDispose { analyzer.close() }
    }

    // 相册选图识别
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { stream -> BitmapFactory.decodeStream(stream) }
                } catch (e: Exception) {
                    null
                }
            }
            if (bitmap == null) {
                message = "无法读取所选图片"
                return@launch
            }
            recognizeBitmap(bitmap) { raw ->
                if (raw == null) {
                    message = "图片中未识别到二维码或条形码"
                } else {
                    val url = UrlPolicy.acceptScanned(raw)
                    if (url != null) {
                        onOpenUrl(url)
                    } else {
                        message = "图片中的内容不是可用网址：${raw.take(32)}"
                    }
                }
            }
        }
    }

    // 相机绑定：有权限且有 PreviewView 时绑定预览 + 分析
    DisposableEffect(hasPermission, previewView, lifecycleOwner) {
        if (!hasPermission || previewView == null) {
            onDispose { }
        } else {
            var provider: ProcessCameraProvider? = null
            var cancelled = false
            val executor = ContextCompat.getMainExecutor(context)
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    if (!cancelled) {
                        try {
                            val p = future.get()
                            provider = p
                            val preview = Preview.Builder().build()
                            preview.setSurfaceProvider(previewView?.surfaceProvider)
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(executor) { proxy -> analyzer.analyze(proxy) }
                            p.unbindAll()
                            p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        } catch (e: Exception) {
                            message = "相机启动失败：${e.message ?: "未知错误"}，可改用相册选图"
                        }
                    }
                },
                executor
            )
            onDispose {
                cancelled = true
                try {
                    provider?.unbindAll()
                } catch (e: Exception) {
                    // 忽略
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("扫码 / 识图打开链接") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (hasPermission) {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }
                        },
                        update = { view -> previewView = view }
                    )
                    Text(
                        text = "将二维码 / 条形码放入画面中，识别到链接后自动打开",
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
                Surface(tonalElevation = 3.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(12.dp)
                    ) {
                        Text(
                            "只接受 http/https 链接；裸域名会自动补全为 https。识别到小说正文页会直接进入阅读模式。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { pickImage.launch("image/*") }) { Text("从相册选图识别") }
                            OutlinedButton(onClick = {
                                analyzer.reset()
                                message = "已重新开始扫码"
                            }) { Text("重新扫码") }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("需要相机权限才能实时扫码", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "不授予相机权限也可以直接使用相册选图识别二维码 / 条形码中的链接。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("授予相机权限")
                    }
                    OutlinedButton(onClick = { pickImage.launch("image/*") }) {
                        Text("从相册选图识别")
                    }
                }
            }
        }
    }
}

private fun recognizeBitmap(bitmap: Bitmap, onResult: (String?) -> Unit) {
    val scanner = BarcodeScanning.getClient()
    val image = InputImage.fromBitmap(bitmap, 0)
    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            val raw = barcodes.firstNotNullOfOrNull { it.rawValue }
            onResult(raw?.takeIf { it.isNotBlank() })
        }
        .addOnFailureListener {
            onResult(null)
        }
        .addOnCompleteListener {
            try {
                scanner.close()
            } catch (e: Exception) {
                // 忽略
            }
            if (!bitmap.isRecycled) bitmap.recycle()
        }
}
