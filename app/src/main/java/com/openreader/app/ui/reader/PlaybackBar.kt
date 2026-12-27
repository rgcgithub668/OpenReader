package com.openreader.app.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openreader.app.playback.PlaybackState
import com.openreader.app.playback.TimerMode

/** 阅读页底部听书条：上一句 / 播放暂停 / 下一句、章节切换、定时状态、停止、听书设置入口。 */
@Composable
fun PlaybackBar(
    state: PlaybackState,
    active: Boolean,
    colors: ReaderColors,
    onPrevSentence: () -> Unit,
    onToggle: () -> Unit,
    onNextSentence: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    onStop: () -> Unit
) {
    Surface(color = colors.barBg, contentColor = colors.barText) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = timerText(state),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = colors.barText
                    )
                    if (active && state.items.isNotEmpty()) {
                        Text(
                            text = "第 ${state.currentIndex + 1} / ${state.items.size} 句",
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = colors.secondary
                        )
                    }
                }
                if (active) {
                    Text(text = "停止", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                    IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Stop, contentDescription = "停止播放", tint = colors.barText)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = onPrevChapter, enabled = active && state.chapterIndex > 0) {
                    Text("上一章", color = colors.barText)
                }
                IconButton(onClick = onPrevSentence, enabled = active && state.items.isNotEmpty()) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "上一句", tint = colors.barText)
                }
                FilledIconButton(
                    onClick = onToggle,
                    enabled = active && state.items.isNotEmpty(),
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(
                        imageVector = if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.playing) "暂停" else "播放"
                    )
                }
                IconButton(onClick = onNextSentence, enabled = active && state.items.isNotEmpty()) {
                    Icon(Icons.Default.SkipNext, contentDescription = "下一句", tint = colors.barText)
                }
                TextButton(onClick = onNextChapter, enabled = active && state.chapterIndex + 1 < state.chapterCount) {
                    Text("下一章", color = colors.barText)
                }
                IconButton(onClick = onOpenChapters, enabled = active && state.chapterCount > 1) {
                    Icon(Icons.Default.Menu, contentDescription = "目录", tint = colors.barText)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "听书设置", tint = colors.barText)
                }
            }
        }
    }
}

@Composable
private fun timerText(state: PlaybackState): String {
    return when (state.timerMode) {
        TimerMode.MINUTES -> {
            val totalSec = (state.timerRemainingMs / 1000).coerceAtLeast(0)
            val m = totalSec / 60
            val s = totalSec % 60
            "定时 ${String.format("%02d:%02d", m, s)} 后暂停"
        }
        TimerMode.CHAPTER -> "定时：播完本章停止"
        else -> if (state.previewingVoice != null) "试听中…" else "听书"
    }
}
