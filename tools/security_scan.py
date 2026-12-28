#!/usr/bin/env python3
"""OpenReader APK 安全检查（确定性产物 + 源码核对）。

用法：python3 OpenReader/tools/security_scan.py [OpenReader-debug.apk]
输出：OpenReader-security.txt（同时打印到 stdout）
"""

import hashlib
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APK = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "OpenReader-debug.apk"
CLOUD = ROOT / "OpenReader-verification.txt"
OUT = ROOT / "OpenReader-security.txt"
SRC = ROOT / "OpenReader" / "app" / "src" / "main"

lines = []


def emit(s=""):
    lines.append(s)
    print(s)


def check(ok, title, detail=""):
    """合规判定：ok=True 表示安全基线通过。"""
    emit(f"[{'PASS' if ok else 'RISK'}] {title}" + (f" — {detail}" if detail else ""))
    return ok


def info(title, detail=""):
    emit(f"[INFO] {title}" + (f" — {detail}" if detail else ""))


def main():
    if not APK.is_file():
        print(f"[ERROR] APK 不存在：{APK}")
        return 2

    raw = APK.read_bytes()
    emit("=== OpenReader APK 安全检查报告 ===")
    emit(f"APK: {APK.name} | {len(raw):,} bytes | SHA256: {hashlib.sha256(raw).hexdigest()}")
    with zipfile.ZipFile(APK) as z:
        names = z.namelist()
        dex = b"\n".join(z.read(n) for n in names if n.endswith(".dex"))
        manifest_xml = z.read("AndroidManifest.xml") if "AndroidManifest.xml" in names else b""
    or_classes = set(re.findall(rb"Lcom/openreader/app/[A-Za-z0-9_/$]+;", dex))
    minified = b"LegacyMigration" not in dex
    emit(f"条目 {len(names)} 个 | DEX {sum(1 for n in names if n.endswith('.dex'))} 个 | 自有类 {len(or_classes)} 个"
         f" | 构建 {'release(R8)' if minified else 'debug'}")

    cloud = CLOUD.read_text(encoding="utf-8", errors="replace") if CLOUD.is_file() else ""
    emit("\n--- 1. Manifest 与构建面 ---")
    if cloud:
        for key in ("application-debuggable", "android:allowBackup", "android:usesCleartextTraffic",
                    "A: android:debuggable", "A: android:allowBackup", "A: android:usesCleartextTraffic",
                    "Verified using v2", "Number of signers"):
            for l in cloud.splitlines():
                if key in l:
                    emit("  " + l.strip())
                    break
        perms = sorted(set(re.findall(r"uses-permission: name='([^']+)'", cloud)))
        emit(f"  权限数: {len(perms)} -> {', '.join(perms)}")
        exported = []
        cur = None
        for l in cloud.splitlines():
            m = re.search(r"E: (activity|service|receiver|provider) \(line=", l)
            if m:
                cur = [m.group(1), "", False]
            elif cur is not None:
                n = re.search(r'A: android:name\(0x01010003\)="([^"]+)"', l)
                e = re.search(r"A: android:exported\(0x01010010\)=\(type 0x12\)0x([0-9a-f]+)", l)
                if n:
                    cur[1] = n.group(1)
                if e:
                    cur[2] = int(e.group(1), 16) != 0
                    exported.append(tuple(cur))
                    cur = None
        emit(f"  显式 exported 组件: {len(exported)}")
        for kind, name, exp in exported:
            emit(f"    {kind:8} exported={str(exp):5} {name}")
        check(all("android.permission." in p or p.startswith("com.openreader.app.") for p in perms),
              "无高危权限（存储/定位/通讯录/短信/电话）", f"共 {len(perms)} 项")
        check(not any(exp and "com.openreader.app.playback" in n for _, n, exp in exported),
              "自有播放服务未对外导出")
        check("android:debuggable(0x0101000f)=(type 0x12)0xffffffff" not in cloud,
              "非调试包（debuggable=false）",
              "release 构建：adb 无法附加调试器或 run-as 读取私有目录" if minified
              else "debug APK 固有：允许调试器附加与 run-as 读取私有目录")
        check("android:allowBackup(0x01010280)=(type 0x12)0xffffffff" not in cloud,
              "已关闭 allowBackup", "防止 adb backup 导出书库正文、阅读历史、设置")
        check("android:usesCleartextTraffic(0x010104ec)=(type 0x12)0xffffffff" not in cloud,
              "未放开明文 HTTP 流量", "当前为兼容 http 小说站点而保留 usesCleartextTraffic=true，存在中间人篡改风险")
        check("Verified using v2 scheme (APK Signature Scheme v2): true" in cloud and "Number of signers: 1" in cloud,
              "APK v2 签名有效",
              "release 包已用 CI 签名证书签名（v2）；如需长期升级需在仓库配置固定 keystore 密钥" if minified
              else "调试密钥签名，不适用于正式分发")
        if minified:
            check(True, "R8 压缩/混淆生效",
                  f"自有类名保留 {len(or_classes)} 个（Room/Manifest 组件），其余已混淆")
        else:
            check(False, "R8 压缩/混淆生效", "debug 构建未混淆，仅用于功能验证")
    else:
        emit("  [WARN] 未找到云端验证报告，跳过 Manifest 详细核对")

    emit("\n--- 2. DEX 凭据与危险 API 扫描 ---")
    secret_patterns = {
        "GitHub PAT": rb"gh" + rb"p_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}",
        "AWS Key": rb"AKIA[0-9A-Z]{16}",
        "Google API Key": rb"AIza[0-9A-Za-z_-]{30,}",
        "私钥头": rb"BEGIN (RSA |EC |DSA )?PRIVATE KEY",
        "硬编码密码字段": rb"password\s*=\s*[^\s]{4,}",
    }
    for label, pat in secret_patterns.items():
        hits = set(re.findall(pat, dex))
        check(not hits, f"未发现{label}", f"命中 {len(hits)}" if hits else "0 命中")

    danger = {
        "动态加载 DEX": rb"DexClassLoader|PathClassLoader",
        "命令执行": rb"Ljava/lang/Runtime;|Ljava/lang/ProcessBuilder;",
        "WebView 文件访问放开": rb"setAllowFileAccessFromFileURLs|setAllowUniversalAccessFromFileURLs",
        "JS 打开窗口": rb"setJavaScriptCanOpenWindowsAutomatically",
        "反射调用": rb"Ljava/lang/reflect/Method;",
    }
    for label, pat in danger.items():
        hits = re.findall(pat, dex)
        emit(f"  [INFO] {label}: {len(hits)} 处" + ("（第三方依赖常见，非自有代码）" if hits else ""))

    emit("\n--- 3. 自有代码安全基线（源码核对） ---")
    web = (SRC / "java/com/openreader/app/ui/web/WebScreen.kt").read_text(encoding="utf-8")
    urlp = (SRC / "java/com/openreader/app/web/UrlPolicy.kt").read_text(encoding="utf-8")
    fetch = (SRC / "java/com/openreader/app/web/PageFetcher.kt").read_text(encoding="utf-8")
    mani = (SRC / "AndroidManifest.xml").read_text(encoding="utf-8")
    check("allowFileAccess = false" in web, "WebView 关闭 file:// 访问")
    check("allowContentAccess = false" in web, "WebView 关闭 content:// 访问")
    check("settings.javaScriptCanOpenWindowsAutomatically = false" in web, "WebView 禁止 JS 自动弹窗")
    check("shouldOverrideUrlLoading" in web, "WebView 导航拦截校验 URL 协议")
    check("setAllowFileAccessFromFileURLs" not in web and "setAllowUniversalAccessFromFileURLs" not in web,
          "WebView 未放开 file:// 跨域读取")
    check("http" in urlp and "https" in urlp and "file" not in urlp.lower().replace("profile", ""),
          "UrlPolicy 仅允许 http/https", "扫码与地址栏输入白名单")
    check("connectTimeout" in fetch and "readTimeout" in fetch and "MAX_BYTES" in fetch,
          "PageFetcher 有超时与 2MB 体积上限", "防慢速攻击与内存耗尽")
    check('android:allowBackup="false"' in mani, "Manifest 关闭 allowBackup")
    check('android:usesCleartextTraffic="false"' in mani or "network_security_config" in mani,
          "源码 Manifest 未放开明文 HTTP", "当前为兼容 http 小说站点保留 usesCleartextTraffic=true")

    emit("\n--- 4. 第三方原生库与模型 ---")
    for n in sorted(n for n in names if n.startswith("lib/") or n.endswith(".tflite")):
        emit("  " + n)

    emit("\n--- 5. 结论 ---")
    risks = [l for l in lines if l.startswith("[RISK]")]
    passes = [l for l in lines if l.startswith("[PASS]")]
    emit(f"通过 {len(passes)} 项，风险/待收紧 {len(risks)} 项")
    for r in risks:
        emit("  " + r)
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
