# 纸阅声（FolioCast）

一款采用**温润纸感社论风（Warm Paper Editorial）**设计的离线优先 Android RSS 阅读器与播客播放器。聚焦个人阅读与深度学习场景，无需云端账号，将图文订阅、分类整理、播客音视频离线缓存、端侧字幕生成与离线双语翻译集成在同一套沉浸式界面中。

---

## 核心特性

### 1. 标准 RSS / Atom / 播客订阅与分类管理
- **自定义订阅源**：支持任意标准 RSS 2.0、Atom 1.0、iTunes 播客与 Podcasting 2.0 XML 地址，支持增量条件请求（ETag / Last-Modified）。
- **分类与迁移**：支持自定义分类文件夹（增删改）、未读/收藏/已离线筛选、全文检索，以及标准 **OPML 2.0** 导入导出与精选示例源一键导入。
- **社论级离线阅读器**：基于 **Room** 本地缓存完整文章正文，支持字号与行距调节、日间纸感 / 夜间墨韵 / 跟随系统主题切换，以及平板/折叠屏自适应列表详情双栏排版。

### 2. 播客音视频播放与自动离线缓存（Media3 & WorkManager）
- **后台播放与控制**：集成 **Jetpack Media3（ExoPlayer + MediaSessionService）**，支持音视频播客、倍速调节（`0.8x–2.0x`）、快退 15s / 快进 30s、睡眠定时、断点续播与全局底部迷你播放器。
- **Wi-Fi 自动下载与容量控制**：通过 **WorkManager** 在后台静默同步更新，默认仅在 Wi-Fi 下自动下载最新剧集，支持全局及单源配置保留集数上限（1–10 集），自动清理超出上限的旧已播缓存；单集移除本地缓存前提供二次确认弹窗防止误触。
- **真离线直读**：播放时通过 `CacheDataSource` 优先读取本地已缓存媒体分片，断网环境下无缝收听。

### 3. 本地字幕与 ML Kit 端侧离线双语翻译（无需录音权限）
- **三层本地字幕来源**：
  1. **RSS 外挂字幕（`RSS`）**：自动识别并加载 Podcasting 2.0 `<podcast:transcript>`（支持 SRT、WebVTT、JSON 及纯文本格式）。
  2. **媒体内嵌字幕轨（`内嵌`）**：播放自带字幕轨的 MP4/HLS 媒体时自动捕获并存入本地数据库。
  3. **直接解码音频识别（`音频识别`）**：针对无外挂字幕的普通播客，通过 Android `MediaExtractor` + `MediaCodec` 直接将音频解码重采样为 16kHz 单声道 PCM，优先推荐使用 **Sherpa-ONNX（SenseVoice-small int8）+ 智能停顿断句**生成带标点与语种自适应的多语种字幕（支持中/英/日/韩/粤及混说），同时保留轻量 **Vosk** 引擎适配低配机型——**全程不调用麦克风，无需录音权限**。
- **ML Kit 端侧离线翻译**：集成 Google ML Kit 语种识别（Language ID）与端侧翻译（On-Device Translation），支持文章双语对照阅读与播客字幕逐条离线翻译，结果持久化缓存至 Room，并在设置页提供离线语言包管理。

---

## 技术栈

| 模块 | 技术选型 |
| :--- | :--- |
| UI 与导航 | Jetpack Compose、Material Design 3、Navigation Compose（`@Serializable` 路由）、Edge-to-Edge |
| 本地持久化 | Room（KSP）、DataStore Preferences |
| 媒体与离线缓存 | AndroidX Media3（ExoPlayer、MediaSessionService、DownloadService、SimpleCache、OkHttpDataSource） |
| 后台调度 | WorkManager（`PeriodicWorkRequest` 周期静默同步） |
| 网络与 XML 解析 | OkHttp + 自研容错 `XmlPullParser`（RSS 2.0 / Atom 1.0 / Podcast / OPML） |
| 端侧字幕与翻译 | Android `MediaExtractor` / `MediaCodec` + Sherpa-ONNX（SenseVoice int8）/ Vosk（`0.3.75`）+ Google ML Kit Language ID & Translate |
| 图片加载与测试 | Coil Compose、JUnit 4、Robolectric |

---

## 权限说明

应用遵循最小权限原则，仅声明以下必要权限：
- `INTERNET` / `ACCESS_NETWORK_STATE`：抓取 RSS 源、下载播客音视频及按需下载离线语言模型。
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK` / `FOREGROUND_SERVICE_DATA_SYNC`：支持 Media3 后台播客播放与离线缓存前台服务。
- `POST_NOTIFICATIONS`（Android 13+ 运行时按需申请）：用于显示锁屏播放控制通知与离线下载进度通知。

---

## 构建与 GitHub 自动发布 APK

### 本地构建与测试
```bash
# 运行本地单元测试（Robolectric）
./gradlew :app:testDebugUnitTest

# 构建 Debug APK
./gradlew :app:assembleDebug
```

### GitHub Actions 自动发布流水线
项目已配置 [`.github/workflows/release-apk.yml`](.github/workflows/release-apk.yml)，通过根目录 [`version.properties`](version.properties) 统一管理 `VERSION_CODE` 与 `VERSION_NAME`：

1. **触发方式**：
   - **代码推送自动发布（`push: branches: [main, master]`）**：向 `main` 或 `master` 分支推送代码时，自动递增 `versionCode` 与 `patch` 版本号，提交 `version.properties`（带 `[skip ci]` 防循环），运行单元测试并构建发布 GitHub Release 与 APK。
   - **手动一键发布（`workflow_dispatch`）**：在 GitHub Actions 页面选择 `patch` / `minor` / `major`（或指定 `custom_version_name`），工作流会自动递增 `versionCode` 与 `versionName`、写回并提交 `version.properties`、运行单元测试、打包 APK 并创建对应 `v*` GitHub Release。
   - **标签推送（`push: tags: v*`）**：推送如 `v1.0.2` 标签时自动递增 `versionCode` 并构建发布对应版本 APK 与 `.sha256` 校验文件。
2. **签名配置（推荐用于覆盖升级）**：
   为保证手机端下载新版 APK 时可直接保留数据覆盖安装，请在 GitHub 仓库 **Settings → Secrets and variables → Actions** 中添加以下 Secrets（`keyAlias` 固定为 `upload`）：
   - `ANDROID_KEYSTORE_BASE64`：Release 签名 `.jks` 文件的 Base64 编码字符串
   - `STORE_PASSWORD`：Keystore 密码
   - `KEY_PASSWORD`：密钥密码

   *(若未配置 Release Secrets，工作流会自动回退使用调试签名构建 Debug APK。)*
