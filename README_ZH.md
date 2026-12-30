<p align="center">
  <img src="docs/logo.png" width="112" alt="KleroPlay Logo" />
</p>

# KleroPlay（澄帧播放器）

**简体中文** | [English](README.md)

> **更名说明**：本项目原名 **Lumi Player**（旧包名 `io.github.lumiplayer.app`），为避免与现有同名播放器冲突，现正式更名为 **KleroPlay（澄帧播放器）**，包名同步更换为 `io.github.polibee.kleroplay`。旧版用户请直接安装新版（因包名变更无法直接覆盖安装）。

**KleroPlay** 是一款基于 Kotlin、Jetpack Compose 与 AndroidX Media3 (ExoPlayer) 构建的极简浅色风格开源安卓视频播放器。

> **开源声明**：本项目基于 [Next Player](https://github.com/anilbeesetti/nextplayer) 二次开发，继续遵循 **GNU General Public License v3.0 (GPLv3)** 开源协议。

---

## 界面预览（简体中文）

| 更多与快捷总览 | 设置与多语言切换 | 媒体元数据服务 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/zh/02_more.png" width="240" alt="更多与快捷总览" /> | <img src="docs/screenshots/zh/03_settings.png" width="240" alt="设置与多语言切换" /> | <img src="docs/screenshots/zh/04_metadata_providers.png" width="240" alt="媒体元数据服务" /> |

| AI 字幕与翻译 | 关于页面 | 媒体库主页 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/zh/05_ai_subtitles.png" width="240" alt="AI 字幕与翻译" /> | <img src="docs/screenshots/zh/06_about.png" width="240" alt="关于页面" /> | <img src="docs/screenshots/zh/01_media.png" width="240" alt="媒体库主页" /> |

---

## 核心特性

- **Apple HIG 极简浅色风设计**：柔和浅灰画布（`#F2F2F7`）搭配纯白圆角分组卡片（`#FFFFFF`），高信息密度与克制留白兼顾，适配 360dp 窄屏。
- **全能 Media3 播放引擎**：支持本地视频、文件夹管理、播放列表及局域网/远程媒体协议（`SMB`、`WebDAV`、`FTP`、`SFTP`），支持硬解/软解切换与 HDR。
- **局域网投屏（电视 + 电脑）**：
  - **电视端（DLNA）**：自动扫描局域网电视设备，推送后切换手机遥控面板（暂停/进度/音量）。
  - **电脑端（浏览器 / 桌面播放器）**：内置支持 HTTP 206 Range 拖动与 Token 鉴权的局域网流媒体服务，支持电脑浏览器直看或一键复制直链用 `PotPlayer` / `VLC` / `mpv` 硬解播放。
- **通用多源媒体元数据**：
  - 原生集成官方 **TMDB** 接口（默认 `include_adult=false`，自动兼容 v3 API Key 与 v4 Read Access Token）。
  - 支持用户自行添加多个标准 REST 元数据服务并配置 Bearer Token 鉴权。
  - 通用片名与年份解析，未匹配时自动回退本地视频帧。
- **AI 语音字幕识别与双语翻译**：
  - **无字幕语音识别（ASR）**：基于 Android 原生 `MediaExtractor` + `MediaCodec` 切片提取音轨（零 FFmpeg 体积膨胀），支持本地视频与 HTTP/HTTPS/WebDAV 流；兼容 OpenAI `/v1/audio/transcriptions`（Groq Whisper、硅基流动、自建 Speaches 等），支持**多节点按优先级自动降级兜底**。
  - **AI 双语字幕翻译**：兼容 OpenAI `/v1/chat/completions`，支持译文高亮 / 原文浅灰双语排版。
  - **本地持久化与管理**：生成的 `.srt` 字幕自动落盘，下次播放同一视频自动挂载；支持播放页 `±0.5s` 时间轴微调、单条/多选删除以及一键导出 `.srt`。
  - **自托管语音识别**：如需无额度限制的私有语音识别，可部署 Faster-Whisper / Speaches 服务。

    [![Vast.ai](https://img.shields.io/badge/Vast.ai-%E8%87%AA%E6%89%98%E7%AE%A1%E8%AF%AD%E9%9F%B3%E8%AF%86%E5%88%AB%20GPU-007AFF?style=for-the-badge)](https://cloud.vast.ai/?ref_id=91181)
- **隐私与安全保护**：
  - 应用级指纹 / 生物识别锁，支持 `FLAG_SECURE` 防最近任务栏缩略图泄露。
  - 可选极简计算器样式伪装锁屏（点击 `=` 键触发指纹解锁）。
  - 可选切后台自动暂停播放并静音。
  - 历史记录支持默认折叠（不展示封面）及「隐藏视频封面」纯文字列表模式。

---

## 本地编译

环境要求：**JDK 17** 与 **Android SDK**。

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest ktlintCheck
```

---

## 免责声明与技术中立原则

KleroPlay 仅作为纯粹的**本地与用户自配置网络媒体播放器工具**，不内置、不提供、不推荐任何视频片源或第三方非官方数据接口。用户自行填写的 API Key、服务器地址及播放的媒体内容均由用户本人负责。

---

## 开源协议

本项目基于 **GNU General Public License v3.0 (GPLv3)** 开源，详见 [LICENSE](LICENSE)。
