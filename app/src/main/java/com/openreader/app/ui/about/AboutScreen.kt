package com.openreader.app.ui.about

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.openreader.app.ui.appVersionName

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val version = appVersionName(LocalContext.current)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("关于与合规") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text("OpenReader $version", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "一个开源安卓听书 + 阅读器（Kotlin + Jetpack Compose + Room）",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            Text("主要功能", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "• 搜索首页：必应 / 百度 / 夸克 / 搜狗四个移动引擎，支持扫码与网址直达\n" +
                    "• 网页阅读模式：自动过滤广告与导航，提取正文后朗读；支持目录识别与整本 / 选章缓存\n" +
                    "• 听书：系统 TTS 逐句朗读、句子高亮、点句跳转、断点续听、后台 / 锁屏 / 通知栏控制、定时停止（含播完本章）、音色试听\n" +
                    "• 朗读纠错：数字单位规范化、乱码跳过、错别字保守纠正、发音词典（内置 + 自定义）\n" +
                    "• 排版：字号 / 行距 / 段距 / 边距 / 字体 / 四种主题 / 滚动与翻页 / 亮度\n" +
                    "• 书架：封面墙、自定义书架（本地 / 网页 / 书源类型）、排序与显示方式\n" +
                    "• 书源：OPDS 目录、RSS / Atom 订阅、公版书库（Gutendex 开放 API）、声明式 JSON 来源\n" +
                    "• 离线缓存：仅 WiFi 默认开启、串行队列、失败重试、按本 / 选章 / 整本缓存",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))
            Text("权限说明", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "• 网络 / 网络状态：搜索、书源抓取、网页缓存，以及「仅 WiFi 缓存」判断\n" +
                    "• 相机：仅用于扫描网页二维码（可拒绝，拒绝后仍可用相册识别）\n" +
                    "• 通知：Android 13+ 用于展示后台播放控制条；拒绝后仍可后台朗读，但通知栏看不到控制条\n" +
                    "• 前台服务（媒体播放）：锁屏 / 返回桌面后保持朗读与通知栏控制\n" +
                    "• 允许 http 明文访问：小说站点多为 http，阅读模式只处理你主动打开的单个页面",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))
            Text("合规说明", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "本应用不内置任何书籍内容、抓取规则包或广告组件：\n" +
                    "• 仅支持标准协议（OPDS / RSS / Gutendex）与用户自己填写的 JSON 来源声明，导入时显式拒绝 rules / xpath / js 等抓取规则字段；\n" +
                    "• 网页正文提取只对用户主动打开的单个页面进行，与浏览器阅读模式同类；不做批量采集、不自动追更、不做付费内容绕过；\n" +
                    "• 缓存仅保存你主动选择缓存的公开页面，可在「离线缓存」随时删除；\n" +
                    "• 请通过合法渠道获取内容，支持正版。",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))
            Text("技术栈", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Kotlin · Jetpack Compose (Material 3) · Navigation Compose · Room + KSP · DataStore · Coroutines · Jsoup · CameraX + ML Kit · MediaSessionCompat · Android TextToSpeech",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
