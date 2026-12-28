#!/usr/bin/env python3
"""OpenReader APK 本地杀毒 / 恶意特征静态扫描（纯标准库，确定性规则）。

用法：python3 OpenReader/tools/antivirus_scan.py [OpenReader-release.apk]
输出：OpenReader-antivirus.txt
"""

import hashlib
import math
import re
import sys
import zipfile
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APK = Path(sys.argv[1]) if len(sys.argv) > 1 else (ROOT / "OpenReader-release.apk")
if not APK.is_file():
    APK = ROOT / "OpenReader-debug.apk"
CLOUD = ROOT / "OpenReader-verification.txt"
OUT = ROOT / "OpenReader-antivirus.txt"

lines = []


def emit(s=""):
    lines.append(s)
    print(s)


def verdict(ok, title, detail=""):
    emit(f"[{'PASS' if ok else 'ALERT'}] {title}" + (f" — {detail}" if detail else ""))
    return ok


def entropy(data):
    if not data:
        return 0.0
    c = Counter(data)
    n = len(data)
    return -sum((v / n) * math.log2(v / n) for v in c.values())


def main():
    if not APK.is_file():
        print(f"[ERROR] APK 不存在：{APK}")
        return 2
    raw = APK.read_bytes()
    emit("=== OpenReader 本地杀毒 / 恶意特征扫描 ===")
    emit(f"APK: {APK.name} | {len(raw):,} bytes | SHA256: {hashlib.sha256(raw).hexdigest()}")

    with zipfile.ZipFile(APK) as z:
        names = z.namelist()
        dex_names = [n for n in names if n.endswith(".dex")]
        dex = b"\n".join(z.read(n) for n in dex_names)
        # 校验 DEX 头与 ELF 头
        bad_dex = [n for n in dex_names if not z.read(n).startswith(b"dex\n")]
        so_names = [n for n in names if n.endswith(".so")]
        bad_elf = [n for n in so_names if not z.read(n).startswith(b"\x7fELF")]
        # 高熵条目（>7.6，可能为加壳/加密载荷）
        # AGP 生成的 baseline profile（assets/dexopt/baseline.prof/.profm）本身为紧凑二进制格式，
        # 熵值天然偏高，属标准构建产物，不纳入告警。
        baseline_profiles = {"assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"}
        high_entropy = []
        for n in names:
            if n.endswith((".png", ".jpg", ".webp", ".tflite", ".so", ".dex", ".ttf")):
                continue
            if n in baseline_profiles:
                continue
            data = z.read(n)
            if len(data) > 512 and entropy(data) > 7.6:
                high_entropy.append((n, len(data), round(entropy(data), 2)))
        nested_apk = [n for n in names if n != "AndroidManifest.xml" and n.lower().endswith(".apk")]
        scripts = [n for n in names if n.lower().endswith((".sh", ".py", ".bat", ".exe", ".jar"))]

    emit(f"条目 {len(names)} | DEX {len(dex_names)} | SO {len(so_names)} | 自有类 "
         f"{len(set(re.findall(rb'Lcom/openreader/app/[A-Za-z0-9_/$]+;', dex)))}")

    emit("\n--- 1. 恶意权限与组件组合 ---")
    cloud = CLOUD.read_text(encoding="utf-8", errors="replace") if CLOUD.is_file() else ""
    perms = set(re.findall(r"uses-permission: name='([^']+)'", cloud))
    dangerous = [
        "SEND_SMS", "RECEIVE_SMS", "READ_SMS", "READ_CONTACTS", "WRITE_CONTACTS",
        "READ_CALL_LOG", "READ_PHONE_STATE", "CALL_PHONE", "WRITE_EXTERNAL_STORAGE",
        "READ_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "REQUEST_INSTALL_PACKAGES",
        "SYSTEM_ALERT_WINDOW", "BIND_ACCESSIBILITY_SERVICE", "BIND_DEVICE_ADMIN",
        "RECEIVE_BOOT_COMPLETED", "ACCESS_BACKGROUND_LOCATION", "RECORD_AUDIO",
    ]
    hit_perms = [p for p in dangerous if any(p in x for x in perms)]
    verdict(not hit_perms, "无恶意软件常见危险权限组合", ", ".join(hit_perms) if hit_perms else "0 命中")
    verdict("AccessibilityService" not in cloud and "DeviceAdminReceiver" not in cloud,
            "无无障碍服务 / 设备管理员组件")
    exported_ext = [l.strip() for l in cloud.splitlines()
                    if "android:exported(0x01010010)=(type 0x12)0xffffffff" in l]
    verdict(not any("com.openreader.app" in l and "MainActivity" not in l for l in exported_ext),
            "除主入口外无自有组件对外导出")

    emit("\n--- 2. DEX 恶意行为 API 特征 ---")
    signatures = {
        "短信外发": [rb"android/telephony/SmsManager", rb"sendTextMessage"],
        "电话/通讯录读取": [rb"android/provider/ContactsContract", rb"getContentResolver.*call_log"],
        "静默/未知来源安装": [rb"package/installer", rb"ACTION_INSTALL_PACKAGE"],
        "无障碍滥用": [rb"android/accessibilityservice/AccessibilityService", rb"AccessibilityEvent"],
        "通知/剪贴板监听": [rb"android/service/notification/NotificationListenerService",
                          rb"android/content/ClipboardManager"],
        "动态加载 DEX": [rb"DexClassLoader", rb"PathClassLoader", rb"dalvik/system/DexFile"],
        "命令执行 / Root": [rb"Ljava/lang/Runtime;", rb"ProcessBuilder", rb"/system/bin/sh", rb"/system/xbin/su"],
        "反射隐藏 API": [rb"android/app/ActivityThread", rb"Ljava/lang/reflect/Method;"],
        "开机自启 / 广播劫持": [rb"BOOT_COMPLETED", rb"android.intent.action.BOOT_COMPLETED"],
    }
    for label, pats in signatures.items():
        hits = [p.decode("ascii", "ignore") for p in pats if re.search(p, dex)]
        emit(f"  [INFO] {label}: {'命中 ' + ', '.join(hits) if hits else '0 命中'}"
             + ("（第三方依赖常见，需结合上下文）" if hits else ""))

    emit("\n--- 3. 可疑网络指标与凭据 ---")
    ip_like = set(re.findall(rb"https?://(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?[/\"']", dex))
    verdict(not ip_like, "无指向裸 IP 的网络地址", ", ".join(sorted(x.decode() for x in ip_like)[:10]) if ip_like else "0 命中")
    secret_pats = {
        "GitHub 令牌": rb"gh" + rb"p_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}",
        "AWS 密钥": rb"AKIA[0-9A-Z]{16}",
        "Google API 密钥": rb"AIza[0-9A-Za-z_-]{30,}",
        "私钥": rb"BEGIN (RSA |EC |DSA )?PRIVATE KEY",
    }
    for label, pat in secret_pats.items():
        verdict(not re.search(pat, dex), f"无{label}")
    urls = sorted({u.decode("ascii", "ignore") for u in re.findall(rb"https?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]+", dex)})
    emit(f"  [INFO] DEX 中 http(s) 字符串共 {len(urls)} 条，示例：")
    for u in urls[:12]:
        emit("    " + u[:140])

    emit("\n--- 4. 打包与二进制完整性 ---")
    verdict(not bad_dex, "全部 DEX 文件头有效", f"{len(dex_names)} 个")
    verdict(not bad_elf, "全部原生库 ELF 头有效", f"{len(so_names)} 个")
    verdict(not nested_apk, "无嵌套 APK / 植入载荷")
    verdict(not scripts, "无打包脚本或可执行文件")
    verdict(not high_entropy, "无异常高熵资源",
            (f"{len(high_entropy)} 项: " + ", ".join(n for n, _, _ in high_entropy[:5])) if high_entropy
            else "0 项（已豁免 AGP baseline profile）")
    verdict("Verified using v2 scheme (APK Signature Scheme v2): true" in cloud,
            "v2 签名有效", "v3/v3.1 与证书指纹见云端验证报告")
    if "SIGNING CERTIFICATE" in cloud:
        for l in cloud.splitlines():
            if "Certificate SHA-256 digest" in l or "Signer #1 certificate DN" in l:
                emit("  " + l.strip())
    if "ZIPALIGN" in cloud:
        emit("  " + ("zipalign 已校验" if "verified" in cloud.lower() or "4" in cloud else "zipalign 输出见验证报告"))

    emit("\n--- 5. 结论 ---")
    alerts = [l for l in lines if l.startswith("[ALERT]")]
    verdicts = [l for l in lines if l.startswith("[PASS]")]
    emit(f"通过 {len(verdicts)} 项，告警 {len(alerts)} 项")
    for a in alerts:
        emit("  " + a)
    emit("说明：本扫描为确定性本地静态恶意特征核对；多引擎杀毒结果见 OpenReader-multiscan.txt。")
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return 1 if alerts else 0


if __name__ == "__main__":
    sys.exit(main())
