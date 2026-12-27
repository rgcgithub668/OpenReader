package com.openreader.app.ui.correction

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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.openreader.app.tts.LexiconEntry
import com.openreader.app.tts.NormalizeConfig
import com.openreader.app.viewmodel.CorrectionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorrectionScreen(
    onBack: () -> Unit,
    viewModel: CorrectionViewModel = viewModel()
) {
    val config by viewModel.config.collectAsStateWithLifecycle()
    val lexicon by viewModel.lexicon.collectAsStateWithLifecycle()
    val engineMessage by viewModel.engineMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var sample by remember {
        mutableStateOf("他说：2024-05-01 09:30 出发，温度 36.5℃，花了￥128 买了 3kg 苹果，单于亲自带队。")
    }
    var word by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(engineMessage) {
        val msg = engineMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeEngineMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("朗读纠错") },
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
            item {
                Text(
                    "所有纠错只作用于朗读文本（TTS 读什么），不会改动小说原文；遇到读错的词可以加进下方发音词典。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 三个规范化开关
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        NormalizeSwitchRow(
                            title = "数字 / 单位 / 符号读法",
                            subtitle = "日期、年份、时刻、章节、版本号、百分数、货币、常见单位转成中文读法；去掉多余的括号与引号",
                            checked = config.numberSymbols,
                            onCheckedChange = { viewModel.setConfig(config.copy(numberSymbols = it)) }
                        )
                        NormalizeSwitchRow(
                            title = "跳过乱码与表情",
                            subtitle = "去掉 emoji、零宽字符、控制字符与替换符；清理后没有可读内容的句子不送去朗读",
                            checked = config.skipGarbage,
                            onCheckedChange = { viewModel.setConfig(config.copy(skipGarbage = it)) }
                        )
                        NormalizeSwitchRow(
                            title = "常见错别字纠正",
                            subtitle = "按内置错别字表纠正读音（例如：自已 → 自己、迫不急待 → 迫不及待），只改朗读",
                            checked = config.fixTypos,
                            onCheckedChange = { viewModel.setConfig(config.copy(fixTypos = it)) }
                        )
                    }
                }
            }

            // 试听
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("试听效果", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = sample,
                            onValueChange = { sample = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("要试听的文本") },
                            minLines = 2,
                            maxLines = 4
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.previewText(sample) }, enabled = sample.isNotBlank()) {
                                Text("试听朗读效果")
                            }
                            OutlinedButton(onClick = { viewModel.previewText("单于带兵到了银行，重新数了数行伍的人数。") }) {
                                Text("试听多音字示例")
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "试听使用阅读页当前选择的音色、语速与音量；只读这一句，读完恢复原来的播放状态。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 新增词典词条
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("新增发音词条", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "词语写原文，朗读写法写“听起来一样”的单音常用字，例如 单于 → 蝉于、银行 → 银杭、重庆 → 崇庆。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = word,
                                onValueChange = {
                                    word = it
                                    formError = null
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("词语（原文）") },
                                singleLine = true,
                                isError = formError != null
                            )
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(
                                value = replacement,
                                onValueChange = {
                                    replacement = it
                                    formError = null
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text("朗读写法") },
                                singleLine = true,
                                isError = formError != null
                            )
                        }
                        if (formError != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(formError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            viewModel.addEntry(word, replacement) { err ->
                                if (err == null) {
                                    word = ""
                                    replacement = ""
                                    formError = null
                                } else {
                                    formError = err
                                }
                            }
                        }, enabled = word.isNotBlank() && replacement.isNotBlank()) {
                            Text("添加到词典")
                        }
                    }
                }
            }

            // 词典列表
            item {
                Text(
                    "发音词典（${lexicon.size} 条，内置词条不可删除或覆盖）",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (lexicon.isEmpty()) {
                item {
                    Text("词典加载中…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                items(lexicon, key = { it.word }) { entry ->
                    LexiconRow(entry = entry, onDelete = { viewModel.deleteEntry(entry.word) })
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun NormalizeSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun LexiconRow(entry: LexiconEntry, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${entry.word}  →  ${entry.replacement}",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (entry.builtin) "内置词条 · 仅影响朗读" else "自定义词条 · 仅影响朗读",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (entry.builtin) {
                Text(
                    "内置",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            } else {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除词条")
                }
            }
        }
    }
}
