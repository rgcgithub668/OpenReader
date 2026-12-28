# OpenReader（Android 听书 / 电子书阅读器）

Kotlin + Jetpack Compose + Material 3 的原生安卓应用（v0.2.0）。核心能力：

- **搜索 / 浏览器式找书**：内置 WebView 浏览器 + 必应/百度/夸克/搜狗四个移动版搜索引擎；搜索框直接输入网址或裸域名可直达网页；页面加载完成后自动识别正文并进入阅读模式（搜索结果页不自动提取，可手动点「阅读模式」）；支持扫二维码 / 条形码和相册选图识别链接
- **网页小说 → 书架**：阅读模式识别到的单篇文章保存为 1 章网页书；带目录的连载页自动识别目录（≥3 章）生成多章网页书，之后可从目录页追加章节；网页书进度独立保存、不互相覆盖
- **离线缓存**：整本/按章缓存队列（单并发、失败自动重试 2 次、可暂停/继续/取消排队/全部重试）、仅 WiFi 缓存开关、缓存占用统计、按书删除缓存或清空全部；未缓存章节在阅读页显示「联网获取本章」
- **听书（TTS）**：系统 TextToSpeech 朗读，单句高亮跟随、上一句/下一句、自动连播到下一章、语速/音高/音量调节、系统音色选择与试听、定时停止（15/30/60 分钟或播完本章）、音频焦点与耳机拔出暂停、后台前台服务 + 通知栏/锁屏 MediaSession 控制
- **朗读纠错**：数字 / 日期 / 时刻 / 章节 / 版本号 / 百分数 / 货币 / 单位中文读法、乱码与 emoji 跳过、常见错别字纠正、发音词典（内置多音字词条不可删，可增删自定义词条，最长匹配、只影响朗读文本不改原文）、试听
- **书架**：底部 3 Tab（搜索 / 书架 / 我的）；「全部」+ 自定义书架分组（按类型筛选：全部/本地/网页/书源）、排序（最近阅读/最近添加/书名）、网格/列表显示、封面墙进度与离线/在听标记；移出规则区分来源（网页书可选保留缓存、本地/书源书彻底删除）
- **书源**：声明式 JSON 书源（OPDS 目录 / RSS·Atom 订阅 / Gutendex 公版书库 API），支持校验、启用停用、删除、浏览导入
- **本地导入**：TXT（自动编码识别，支持 GBK）/ EPUB 解析入库
- **历史记录**：浏览 / 阅读 / 搜索三类，各自去重置顶、最多 200 条，可单删或清空
- **数据存储**：Room（书籍元数据 / 章节 / 书架 / 历史 / 缓存任务 / 词典）+ 正文文件（`filesDir/books/{bookId}/{idx}.txt`）+ DataStore（设置与书源）；旧版 `library_json` 数据首次启动自动迁移

> 合规说明：本项目不内置任何抓取规则或盗版书源，书源定义只接受标准的目录/订阅/开放 API 协议；浏览器与阅读模式仅对用户主动访问的公开网页做正文提取，仅用于导入本地合法内容与公版/授权开放内容。

---

## 构建环境要求

| 项目 | 要求 |
|------|------|
| 系统 | Windows 10 / 11 64 位 |
| 内存 | 8 GB 起（建议 16 GB） |
| 磁盘 | 预留 10 GB 以上（Android Studio + SDK + 依赖缓存） |
| JDK | **17**（Android Studio 自带，无需另装） |
| 网络 | 首次构建需联网下载 Gradle 8.7 与依赖 |

工程已内置 Gradle Wrapper（`gradlew` / `gradlew.bat` + `gradle-wrapper.jar`），**不需要单独安装 Gradle**。

---

## 方式一：Android Studio（推荐，点击即可）

### 1. 安装 Android Studio

- 官网下载：https://developer.android.google.cn/studio （国内访问快）或 https://developer.android.com/studio
- 一路默认安装即可，首次启动向导里选 **Standard**，让它自动下载 Android SDK。

### 2. 解压工程

把 `OpenReader-source.zip` 解压到**不含中文和空格**的路径，例如：

```
D:\AndroidProjects\OpenReader
```

确认该目录下直接能看到 `settings.gradle.kts`、`build.gradle.kts`、`app` 文件夹（而不是再套一层 `OpenReader\OpenReader`）。

### 3. 打开并同步

1. Android Studio → **File → Open**，选择 `D:\AndroidProjects\OpenReader` 这个文件夹；
2. 弹出 “Trust Project” 点 **Trust**；
3. 右下角开始 **Gradle Sync**，首次会下载 Gradle 8.7 和依赖，耐心等 5–30 分钟（看网络）。

同步过程中如提示缺少 SDK，点击提示里的 **Install missing platform(s) and sync** 安装：

- Android 14.0 (API 34) 平台
- Android SDK Build-Tools 34.0.0

（手动安装路径：**Tools → SDK Manager → Android 14.0 (UpsideDownCake)** 勾选，Apply。）

### 4. 确认 JDK 为 17

**File → Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK**：

选择 Android Studio 自带的 `jbr-17`（JetBrains Runtime 17）。不要选 JDK 11 或 21，避免版本不匹配报错。

### 5. 生成 APK

菜单 **Build → Build Bundle(s) / APK(s) → Build APK(s)**。

构建完成后右下角提示里点 **locate**，APK 位于：

```
app\build\outputs\apk\debug\app-debug.apk
```

### 6. 安装到手机

- **USB 安装**（推荐）：手机开启开发者选项和 USB 调试，连电脑后执行
  ```
  adb install -r app\build\outputs\apk\debug\app-debug.apk
  ```
  （`adb` 在 `C:\Users\<用户名>\AppData\Local\Android\Sdk\platform-tools\`）
- **拷贝安装**：把 APK 发到手机，点开安装，按提示允许“安装未知来源应用”。

> Debug 版 APK 已用调试证书签名，可直接安装使用。正式发布使用 release 构建：`app/build.gradle.kts` 已配置 `signingConfigs.release`、`isMinifyEnabled = true`（R8 混淆）与 `isShrinkResources = true`；执行 `gradlew.bat assembleRelease` 前需准备自己的 keystore，并通过环境变量 `OR_KEYSTORE`、`OR_KEYSTORE_PASSWORD`、`OR_KEY_ALIAS`、`OR_KEY_PASSWORD` 传入（路径相对 `app` 模块目录，默认读取 `app/release.keystore`）。

---

## 方式二：纯命令行（不装 Android Studio）

### 1. 安装 JDK 17

任选其一：

- `winget install Microsoft.OpenJDK.17`（管理员 PowerShell）
- 或下载 Eclipse Temurin 17 / Oracle JDK 17 安装包

装好后设置环境变量 `JAVA_HOME` 指向 JDK 17 安装目录，并验证：

```
java -version
```

应显示 `17.x`。

### 2. 安装 Android 命令行工具

1. 打开 https://developer.android.com/studio#command-line-tools-only ，下载 Windows 版 `commandlinetools-win-*_latest.zip`；
2. 解压到 `C:\Android\sdk\cmdline-tools\latest\`，最终目录结构应为：

```
C:\Android\sdk\cmdline-tools\latest\bin\sdkmanager.bat
```

（注意：压缩包里默认是 `cmdline-tools\bin`，需要**再套一层 `latest` 文件夹**，否则 sdkmanager 不认。）

3. 设置环境变量：

| 变量 | 值 |
|------|----|
| `ANDROID_HOME` | `C:\Android\sdk` |
| `Path` 追加 | `%ANDROID_HOME%\platform-tools`、`%ANDROID_HOME%\cmdline-tools\latest\bin` |

4. 打开新的终端，安装 SDK 组件：

```
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
```

`--licenses` 一路输入 `y` 回车接受。

### 3. 编译

在工程目录（`settings.gradle.kts` 所在目录）执行：

```
gradlew.bat assembleDebug
```

首次会自动下载 Gradle 8.7 和依赖。成功后 APK 在：

```
app\build\outputs\apk\debug\app-debug.apk
```

安装：

```
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

---

## 常见问题

| 现象 | 处理 |
|------|------|
| Gradle 下载很慢 / 超时 | 编辑 `gradle\wrapper\gradle-wrapper.properties`，把 `distributionUrl` 改为国内镜像：`https\://mirrors.cloud.tencent.com/gradle/gradle-8.7-bin.zip` |
| 依赖下载慢 | 在 `settings.gradle.kts` 的 `pluginManagement.repositories` 和 `dependencyResolutionManagement.repositories` 里，在 `google()` 前加 `maven("https://maven.aliyun.com/repository/google")`、`maven("https://maven.aliyun.com/repository/public")` |
| `SDK location not found` | 在工程根目录新建 `local.properties`，内容写 `sdk.dir=C:/Android/sdk`（Android Studio 打开时会自动生成） |
| `Unsupported class file major version` / JDK 相关报错 | 改用 JDK 17 运行 Gradle（见上文第 4 步 / 方式二第 1 步） |
| 同步报 AGP 版本不兼容 | 确认工程根目录 `build.gradle.kts` 中 AGP 为 `8.5.2`、Kotlin 为 `1.9.24`，Gradle 为 `8.7`，不要单独升级其中某一项 |
| 路径含中文导致奇怪报错 | 把工程移到纯英文路径（如 `D:\OpenReader`）再试 |
| 手机安装提示解析失败 | 确认 `minSdk 24`（Android 7.0 及以上），且安装的是 `debug\app-debug.apk` |

---

## 应用内上手路径

1. 打开 App 默认在 **搜索** 首页：输入书名/关键词会按所选引擎搜索；直接输入或粘贴网址、裸域名会直达网页，识别到小说正文后自动进入阅读页；右上角扫码按钮可实时扫码或从相册选图识别链接。
2. 在浏览器页底部可随时点 **阅读模式** 手动提取正文；识别成功后自动保存为网页书并进入阅读页（未进书架，阅读页顶栏点「加入书架」）。
3. 阅读页：点正文任意句可跳转朗读位置；点 **Aa** 调整字号、行距、段距、边距、字体、四种主题（纸白/羊皮/护眼绿/夜间）、滚动/翻页、亮度；顶栏 **目录** 可看每章缓存状态并切章；**设置** 打开听书设置（语速、音高、音量、音色与试听、定时停止）。
4. 未缓存的网页章节会在正文区显示 **联网获取本章 / 加入缓存队列 / 缓存全书**；缓存进度与占用可在 **我的 → 离线缓存** 查看与管理。
5. **书架** 页：顶部为「全部」与自定义分组标签（右上角「管理」可新建/编辑/解散分组，设置类型、排序、显示方式）；点封面右下角 `⋮`（列表视图为行尾 `⋮`）可管理所属书架或移出书架；右下角 `+` 导入本地 TXT / EPUB。
6. **我的** 页：历史记录、离线缓存、书源管理、导入本地书籍、扫码/识图、朗读纠错与发音词典、仅 WiFi 缓存开关、**仅允许 HTTPS 访问**开关、关于与合规说明。书源页点 **添加示例** 可加入 Gutendex 公版书库、RSS 示例书源，或粘贴自定义 JSON 书源。

---

## 权限与开发说明

| 权限 | 用途 |
|------|------|
| `INTERNET` / `ACCESS_NETWORK_STATE` | 搜索、浏览网页、抓取缓存章节、订阅书源；判断是否 WiFi 以执行「仅 WiFi 缓存」 |
| `CAMERA` | 扫码实时识别（可选，拒绝后仍可用相册选图识别） |
| `POST_NOTIFICATIONS` | Android 13+ 显示后台听书通知 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 后台播放前台服务（媒体播放类型） |

- 新增依赖：Room 2.6.1（KSP 1.9.24-1.0.20）、androidx.media 1.7.0、CameraX 1.3.4、ML Kit barcode-scanning 17.3.0（内置模型，无需 Play 服务）、Jsoup 1.17.2。
- 离线校验脚本（均不需要 JDK）：`python3 tools/validate.py`（XML、括号配平、package 与 import 声明）、`python3 tools/verify_apk.py`（DEX 功能覆盖 T01–T20）、`python3 tools/security_scan.py`（Manifest / 权限 / 导出组件 / 凭据 / WebView 安全基线）、`python3 tools/antivirus_scan.py`（恶意权限与 API 特征、裸 IP、二进制完整性）。
- CI 工作流 `.github/workflows/android.yml`：云端构建 release 包（R8 混淆 + 资源缩减 + 签名）、ClamAV 杀毒扫描、`aapt` / `apksigner` / `zipalign` 验证并上传产物；`tools/ci_build.py` 可一键触发并拉回产物。
- 安全说明：WebView 已关闭 `file://` / `content://` 访问、禁止 JS 弹窗与网页权限申请、拦截非 http(s) 导航并禁混合内容；Manifest 已关闭 `allowBackup`；「仅允许 HTTPS 访问」开关可一键阻断所有明文 http 访问（默认关闭以兼容 http 小说站）。
- 构建状态：debug 包已通过 GitHub Actions 云端真实编译与 14 引擎杀毒扫描；release 加固配置已落盘并通过静态校验，需在有有效 GitHub 凭据或本地 JDK 17 + SDK 34 的环境执行 `assembleRelease` 完成编译验证。
