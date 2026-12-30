<p align="center">
  <img src="docs/logo.png" width="112" alt="KleroPlay Logo" />
</p>

# KleroPlay

[简体中文](README_ZH.md) | **English**

> **Rename Notice:** Formerly known as **Lumi Player** (`io.github.lumiplayer.app`). Renamed to **KleroPlay** (`io.github.polibee.kleroplay`) to avoid naming collisions with existing media players. If you previously installed Lumi Player, please uninstall it or install KleroPlay alongside it.

**KleroPlay** is a clean, minimalist, open-source Android video player built with Kotlin, Jetpack Compose, and AndroidX Media3 (ExoPlayer).

> **Attribution:** Forked from [Next Player](https://github.com/anilbeesetti/nextplayer) and licensed under the **GNU General Public License v3.0 (GPLv3)**.

---

## Screenshots (English)

| More & Overview | Settings & Language | Metadata Providers |
| :---: | :---: | :---: |
| <img src="docs/screenshots/en/02_more.png" width="240" alt="More Overview" /> | <img src="docs/screenshots/en/03_settings.png" width="240" alt="Settings & Language" /> | <img src="docs/screenshots/en/04_metadata_providers.png" width="240" alt="Metadata Providers" /> |

| AI Subtitles & Translation | About | Media Library |
| :---: | :---: | :---: |
| <img src="docs/screenshots/en/05_ai_subtitles.png" width="240" alt="AI Subtitles" /> | <img src="docs/screenshots/en/06_about.png" width="240" alt="About KleroPlay" /> | <img src="docs/screenshots/en/01_media.png" width="240" alt="Media Library" /> |

---

## Key Features

- **Apple HIG Minimalist Light UI**: Clean grouped cards (`#F2F2F7` canvas + `#FFFFFF` surfaces), restrained semantic accents, and narrow-screen-safe responsive layout.
- **High-Performance Media3 Playback**: Local files, folders, playlists, and network media (`SMB`, `WebDAV`, `FTP`, `SFTP`) with hardware/software decoding and HDR support.
- **LAN Casting (TV + PC)**:
  - **TV (DLNA)**: Auto-discovers LAN DLNA renderers with full mobile remote controls.
  - **PC / Browser**: Built-in Range-capable LAN HTTP server with token protection for instant browser playback or direct stream URLs (`PotPlayer`, `VLC`, `mpv`).
- **Generic Multi-Provider Metadata**:
  - Built-in official **TMDB** API client (`include_adult=false` by default, supporting v3 API Key & v4 Read Access Token).
  - Support for adding multiple user-configured standard REST metadata servers with Bearer Token authentication.
  - Automatic generic filename parsing (movie title + release year) with local video frame fallback.
- **AI Subtitles & Bilingual Translation**:
  - **Speech-to-Subtitle (ASR)**: Native Android `MediaExtractor` + `MediaCodec` audio chunking (zero FFmpeg bloat), compatible with OpenAI `/v1/audio/transcriptions` (Groq Whisper, SiliconFlow, self-hosted Speaches) with **multi-node automatic failover**.
  - **AI Bilingual Translation**: OpenAI-compatible `/v1/chat/completions` translation with styled dual-language output.
  - **Persistent Subtitle Management**: Auto-loads saved AI subtitles on replay, supports `±0.5s` timing sync, single/batch deletion, and one-click `.srt` export.
  - **Self-Hosted Speech Recognition**: Deploy your own Faster-Whisper / Speaches GPU instance for private, unlimited transcription.

    [![Vast.ai](https://img.shields.io/badge/Vast.ai-Self--Hosted%20ASR%20GPU-007AFF?style=for-the-badge)](https://cloud.vast.ai/?ref_id=91181)
- **Privacy & Security**:
  - Biometric / fingerprint app lock with `FLAG_SECURE` recent-apps protection.
  - Optional minimalist calculator-style disguised lock screen.
  - Auto-pause & mute when moving to background.
  - Collapsible watch history (default collapsed) and hide-video-cover mode.

---

## Build from Source

Requires **JDK 17** and **Android SDK**.

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest ktlintCheck
```

---

## Disclaimer & Technology Neutrality

KleroPlay is strictly a **local and user-configured network media player**. It does **not** bundle, host, promote, or provide any media content, video streams, or unofficial third-party metadata endpoints. Users are solely responsible for any API keys, servers, or media files they configure.

---

## License

This project is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) for details.
