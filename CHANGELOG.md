# Changelog

All notable changes to ScatterMaster are documented in this file.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/).

## [1.3.0] - 2026-12-02

### Added
- **Resilient Wake & Automatic Music Pause**: `MusicFocusController` requests transient audio focus and dispatches media pause/play fallbacks when capture starts/ends; `WakePhraseMatcher` handles phonetic/noisy variants over music or distant mics.
- **Raw WAV Recording & Playback**: `AudioWavRecorder` saves 16 kHz mono PCM16 `.wav` recordings (`filesDir/recordings/`) for spoken thoughts, with direct playback inside `TraceInspectorSheet`.
- **Cloud-First Transcription & Earbud Routing**: `CloudAudioTranscriber` prioritizes Gemini 3 (`gemini-3.5-transcribe` via Interactions API and `gemini-3.5-flash` via `generateContent`) and optional OpenAI-compatible STT endpoints, retaining Android `SpeechRecognizer` as offline/no-key fallback; `AudioRoutingHelper` handles Bluetooth SCO/BLE communication routing asynchronously.
- **Gemini 3 Multimodal Primary Engine**: Uploaded photos and videos (up to 14 MB inline) use Gemini 3 (`gemini-3.5-flash`) as primary analyzer across Android and macOS, with ML Kit / Apple Vision OCR as offline fallbacks.
- **Documentation & GitHub Workflows**: Added `README.md`, `docs/SETUP_AND_SYNC.md`, `SECURITY.md`, `CONTRIBUTING.md`, `scripts/package_macos_app.sh`, and GitHub Actions CI + Release workflows.

## [1.2.0] - 2026-12-02

### Added
- **macOS Companion App (`ScatterMasterMac`)**: Native SwiftUI 3-pane desktop app with Menu Bar quick capture, Apple Vision OCR, AVFoundation video metadata extraction, and Light/Dark/System themes.
- **Google Account OAuth 2.0 Sync**: PKCE OAuth 2.0 sync over Google Drive `appDataFolder` (`scattermaster_sync_v1.json`) with deterministic Last-Write-Wins + tombstone merging across Android and macOS.
- **Date-Aware Multimedia & Text Ingestion**: `DateAndPlacementResolver` extracts explicit/relative dates and links incoming notes with existing captures, rituals, and rewards.

## [1.0.0] - 2026-12-02

### Added
- Initial Android release: hands-free voice capture (`VoiceWakeService`), bottom-corner pull pop-up notepad (`CornerPullContainer`, `EdgeGestureOverlayService`, `QuickCaptureActivity`), explainable two-bucket AI classification with `ClassificationTrace`, Daily Rituals with end-of-day check-in, Milestone Rewards, 24-hour time analytics, and Physical Notebook Bridge export (`.txt`, `.md`, `.json`).
