# Changelog

All notable changes to ScatterMaster are documented in this file.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/).

## [1.4.0] - 2026-12-02

### Added
- **Two Separate Engines (Independent Keys & Verification)**:
  - **Voice Transcription Engine (Android `"Hey Notepad"` & Floating Bubble)**: Choose between **Cloud Transcription** (`Paste Transcription API Key (Groq recommended)` with auto-detection, live chunked Groq streaming, and a real 16 kHz `.wav` audio test before revealing `Verified` status) and **Local On-Device Models**.
  - **AI Classification & Cross-Referencing Engine (Android & macOS)**: Dedicated AI Engine key flow (Groq, Gemini, OpenAI, OpenRouter) with `/models` live model selection, verification test, and optional Android on-demand **Local LLM** (`System Gemini Nano` via ML Kit GenAI or `.litertlm` via LiteRT-LM with automatic unload).
- **Multi-Node Cross-Referencing**: `CrossReferenceContextBuilder` supplies adjacent previous/forward timeline notes, topically matching notes, Daily Rituals, and Milestone Rewards so AI classification cites `crossReferencedEntryIds` and `crossReferenceSummary` in `ClassificationTrace`.
- **Comprehensive & Dynamic Offline STT Catalog**: Integrated `sherpa-onnx` 1.13.3 + `onnxruntime` 1.24.3 with 27 curated models (Kroko Streaming, Streaming Zipformer/Paraformer, Moonshine, Parakeet TDT, Canary, SenseVoice, Dolphin, Whisper INT8) plus live refresh from `k2-fsa/sherpa-onnx` GitHub Releases (`asr-models`), displaying all 7 metadata attributes with zero pre-bundled weights.
- **Floating Bubble Overlay, Assistant Role & 5-Second Review**: Added `ScatterAccessibilityService` movable floating capture bubble across apps and lit lock screen, `ScatterInteractionService` (`ROLE_ASSISTANT`) bottom-corner swipe, `"Stop Notepad"` / Stop-button recording lifecycle (no silence cutoff), 5-second editable countdown review (paused when typing/touching), DictateKeyboard-clean in-app Quick Notepad, and guided onboarding wizard.

### Fixed
- **Bottom Tabs Unblocked**: Removed `CornerPullContainer` from `MainActivity` so `Stream` and `Rhythm` bottom navigation tabs respond cleanly.
- **Zero Placeholder Data**: Removed pre-seeded sample thoughts, rituals, and rewards from both Android (`ScatterDatabase` v4 migration) and macOS (`ScatterStore`).
- **macOS Review Scope**: Dedicated `ScatterMasterMac` strictly to reviewing synced entries, habits, milestone rewards, and AI introspection (no `"Hey Notepad"` or transcription engine on Mac).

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
