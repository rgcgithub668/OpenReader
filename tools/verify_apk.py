#!/usr/bin/env python3
"""对 OpenReader APK 做产物级功能覆盖核对：扫描 DEX 字符串与 APK 条目，对照开发任务清单 T01–T21。

用法：python3 OpenReader/tools/verify_apk.py [OpenReader-debug.apk]
"""

import hashlib
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APK = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "OpenReader-debug.apk"
VERIFY_TXT = ROOT / "OpenReader-verification.txt"

CHECKS = [
    ("T01", "Room 数据层 + 正文文件 + 旧数据迁移", [
        "Lcom/openreader/app/data/db/AppDatabase;", "BookEntity", "ChapterEntity",
        "ShelfEntity", "BookShelfEntity", "HistoryEntity", "CacheTaskEntity",
        "LexiconEntity", "ChapterStore", "LegacyMigration", "migrated_v1",
    ]),
    ("T02", "仓库层与 AppGraph", [
        "LibraryRepository", "HistoryRepository", "LexiconRepository",
        "CacheTaskRepository", "AppGraph", "OpenReaderApp", "library_json",
    ]),
    ("T03", "底部 3 Tab + 路由表 + 我的页 + 本地导入", [
        "SearchHomeScreen", "ShelfScreen", "MeScreen", "NavigationBar",
        "AboutScreen", "LocalImporter", "importLocal",
    ]),
    ("T04", "搜索首页（4 引擎 / URL 判定 / 最近搜索）", [
        "SearchHomeViewModel", "SearchEngine", "cn.bing.com/search?q=",
        "m.baidu.com/s?word=", "quark.sm.cn/s?q=", "m.sogou.com/web/searchList.jsp?keyword=",
        "最近搜索", "继续阅读", "继续听",
    ]),
    ("T05", "内置浏览器 WebScreen + WebViewModel", [
        "WebScreen", "WebViewModel", "evaluateJavascript", "阅读模式",
    ]),
    ("T06", "正文提取器 + 目录识别 + 抓取", [
        "ArticleExtractor", "PageFetcher", "CatalogDetector", "org/jsoup/Jsoup",
    ]),
    ("T07", "网页阅读模式页（正文 / 听书条 / 缓存）", [
        "ReaderScreen", "ReaderViewModel", "本章还没有缓存到本地",
        "联网获取本章", "加入缓存队列", "PlaybackBar",
    ]),
    ("T08", "历史记录（搜索 / 浏览 / 阅读）", [
        "HistoryScreen", "HistoryViewModel", "HistoryDao", "历史记录", "浏览记录",
    ]),
    ("T09", "朗读规范化内核 + 发音词典", [
        "TextNormalizer", "ChineseNumbers", "PronunciationLexicon",
        "SentenceSplitter", "SentenceItem", "NormalizeConfig",
    ]),
    ("T10", "听书设置底弹层 + 朗读纠错页", [
        "CorrectionScreen", "CorrectionViewModel", "试听", "定时", "音色",
    ]),
    ("T11", "播放引擎 + 进度持久化 + 断点续听", [
        "PlaybackEngine", "TtsController", "PlaybackState", "jumpToSentence",
        "saveProgress",
    ]),
    ("T12", "后台播放服务 + 通知 + MediaSession + 音频焦点", [
        "PlaybackService", "MediaSessionCompat", "AudioFocusRequest",
        "com.openreader.app.action.SYNC", "android.media.AUDIO_BECOMING_NOISY",
    ]),
    ("T13", "定时播完本章 + 音色试听", [
        "previewVoice", "previewText", "已播完本章，定时停止", "setTimerChapter",
    ]),
    ("T14", "Aa 排版面板 + 段落渲染 + 主题 + 亮度", [
        "ReaderSettings", "ReaderThemes", "fontSize", "lineHeight",
        "paragraphSpacing", "horizontalPadding", "亮度",
    ]),
    ("T15", "首页继续阅读 / 继续听卡片", [
        "continueBooks", "pendingAutoPlay", "继续听", "继续阅读",
    ]),
    ("T16", "扫码 CameraX + ML Kit + 相册 + URL 白名单", [
        "ScanScreen", "UrlPolicy", "acceptScanned", "BarcodeScanning",
        "libbarhopper_v3.so", "mlkit_barcode_models",
    ]),
    ("T17", "书架封面墙 + 多书架 CRUD", [
        "ShelfSort", "ShelfDisplay", "createShelf", "updateShelf",
        "deleteShelf", "移出书架",
    ]),
    ("T18", "移出 / 删除规则", [
        "removeFromLibrary", "deleteCache", "clearAllCache",
        "reAddToLibrary", "purgeBook", "保留缓存",
    ]),
    ("T19", "目录识别 + 缓存队列内核", [
        "CacheManager", "CacheQueueState", "waitingWifi",
        "requeueAllFailed", "fetchNow",
    ]),
    ("T20", "离线缓存管理页 + 队列面板", [
        "CacheScreen", "CacheViewModel", "totalSize", "仅 WiFi",
        "重新加入书架", "清空全部",
    ]),
]


def main():
    if not APK.is_file():
        print(f"[ERROR] APK 不存在：{APK}")
        return 2
    raw = APK.read_bytes()
    sha = hashlib.sha256(raw).hexdigest()
    print(f"APK: {APK}")
    print(f"大小: {len(raw):,} bytes | SHA256: {sha}")
    with zipfile.ZipFile(APK) as z:
        names = z.namelist()
        dex_blob = b"\n".join(z.read(n) for n in names if n.endswith(".dex"))
    print(f"DEX 文件: {sum(1 for n in names if n.endswith('.dex'))} 个，合计 {len(dex_blob):,} bytes；条目总数 {len(names)}")
    or_classes = set(re.findall(rb"Lcom/openreader/app/[A-Za-z0-9_/$]+;", dex_blob))
    print(f"com.openreader.app 自有类: {len(or_classes)} 个")
    print("\n=== 任务级产物核对 ===")
    failed = []
    for code, title, keys in CHECKS:
        miss = [k for k in keys if k.encode("utf-8") not in dex_blob and not any(k in n for n in names)]
        status = "通过" if not miss else "缺失"
        print(f"{code} [{status}] {title}" + (f" | 缺失: {', '.join(miss)}" if miss else ""))
        if miss:
            failed.append((code, miss))
    if VERIFY_TXT.is_file():
        txt = VERIFY_TXT.read_text(encoding="utf-8", errors="replace")
        print("\n=== 云端 aapt / apksigner 关键字段 ===")
        for line in txt.splitlines():
            if any(tag in line for tag in (
                "package: name=", "sdkVersion:", "targetSdkVersion:", "uses-permission:",
                "application-label:'", "launchable-activity:",
                "A: android:name(0x01010003)=\"com.openreader.app.OpenReaderApp\"",
                "A: android:name(0x01010003)=\"com.openreader.app.playback.PlaybackService\"",
                "A: android:foregroundServiceType", "Verified using v2",
                "Number of signers", "uses-feature-not-required",
            )):
                print(" ", line.strip())
    print(f"\n结论: {len(CHECKS) - len(failed)}/{len(CHECKS)} 项在 APK 中命中")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
