# Changelog

All notable pre-1.0 beta/feature builds of ScatterMaster are documented in this file.
ScatterMaster is currently in active pre-1.0 feature development (`0.x` beta series — major `1.0.0` has not yet been formally released).
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/).

## [0.7.0-beta.1] - 2026-12-03

### Added
- **Multi-Date Structured Physical Note Parser (`Date: DD/MM/YY` + Numbered Pointers)**: Pasting structured physical notebook transcripts in Quick Notepad, Ingest, Mac Thought Stream, or Mac Thought Studio (`⌘N`) automatically splits each top-level pointer (`1.`, `2.`, ...) into individual notes anchored cleanly to their `Date:` header (`TimeBlock.UNCLASSIFIED`, `hourOfDay = -1`, tagged `Physical note`), while preserving sub-bullets (`a.`, `b.`, `- ...`) inside their parent note.
- **Dedicated Analytics & Export Tabs (Android & macOS)**: Split `Analytics` (scoped filters `All Time` / `30 Days` / `7 Days` / `Today`, KPIs, category bars, 14-day trend, 24-hour circadian chart including `Swift Charts` on macOS, top tags, AI synthesis) and `Export` (`All`, `Last 30 Days`, `Last 7 Days`, `This Day`, `Previous Day`, `Custom Range` with native date pickers, `.json`, `.jsonl`, `.csv`, `.md`, `.txt`).
- **Instant Bidirectional LAN & Google Drive Auto-Sync**: Added `AndroidLanSyncServer` (`_scattermaster-android._tcp.`, port `8766`) and macOS `AndroidPeerSyncClient` (`NWBrowser`) plus debounced auto-sync on captures, edits, deletions, rituals, rewards, and settings changes.
- **macOS Thought Recording Studio (`⌘N`) & Engine 2/3 Parity**: Built dedicated composer tailored for **Spokenly (`NVIDIA Parakeet` on Apple Silicon)** with `MacRewordingEngine`, synced Engine 2 & Engine 3 multi-key failover pools, delete confirmation dialogs (`AlertDialog` / `.confirmationDialog`), and prompt-free `0600` local Application Support credential storage on macOS.
- **Upgraded Engine 3 Multimodal Vision Pipeline**: Multi-key failover across Gemini (`AIza`), Groq (`gsk_`), OpenRouter (`sk-or-`), and OpenAI (`sk-`), plus Android video audio-track extraction (`MediaExtractor`/`MediaMuxer` → `CloudAudioTranscriber`) fused with 4-frame keyframe vision analysis.

### Removed
- Removed legacy physical-notebook page reconciliation badges (`p. 20`, `"Log to notebook"`, `"Physical notebook bridge"`) and macOS Android Wake Phrase fields.

## [0.6.0-beta] - 2026-12-02

### Added
- Material 3 Expressive redesign, reliable lock-screen/screen-on voice wake latch, Bluetooth SCO-to-A2DP chime timing, Assistant full-screen edge glow, floating bubble static active colors, KWS startup crash circuit breaker (`KwsCrashGuard`), multi-key API failover executor, post-stop AI Rewording, Gemini Files API video support (up to 2 GB), and upfront Guided Setup Wizard.

## [0.4.0-alpha] - 2026-12-02

### Added
- Separated Engine 1 (Speech Transcription: Cloud audio-probed + 27-model curated `Sherpa-ONNX` catalog + dynamic catalog refresh) and Engine 2 (Cloud AI + optional on-demand Gemini Nano / LiteRT-LM), multi-node timeline cross-referencing, movable accessibility floating capture bubble, 5-second editable review, and zero placeholder seed data.

## [0.3.0-alpha] - 2026-12-02

### Added
- `MusicFocusController`, 16 kHz `.wav` recording (`AudioWavRecorder`) with trace playback, Bluetooth SCO/BLE routing (`AudioRoutingHelper`), `README.md`, `docs/SETUP_AND_SYNC.md`, `SECURITY.md`, `CONTRIBUTING.md`, `scripts/package_macos_app.sh`, and GitHub Actions CI + Release workflows.

## [0.2.0-alpha] - 2026-12-02

### Added
- macOS companion app (`ScatterMasterMac`) 3-pane SwiftUI architecture, Menu Bar quick capture, Apple Vision OCR, AVFoundation metadata extraction, Google OAuth 2.0 PKCE + Drive `appDataFolder` sync, and `DateAndPlacementResolver`.

## [0.1.0-alpha] - 2026-12-02

### Added
- Initial pre-1.0 Android prototype: hands-free voice capture (`VoiceWakeService`), explainable two-bucket AI classification with `ClassificationTrace`, Daily Rituals, Milestone Rewards, and time analytics.
