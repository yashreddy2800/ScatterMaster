# ScatterMaster

**ScatterMaster** is a low-friction personal capture, habit, and reflection system for **Android** and **macOS** built to support **scatterfocus** (intentional mind wandering) without breaking flow or feeding digital distractions.

It captures fleeting thoughts hands-free or with a corner pull, saves raw voice audio, transcribes via cloud-first AI (with offline fallback), sorts entries transparently into **Daily Rituals** (1% daily practices) and **Milestone Rewards** (earned treats unlocked by milestones), bridges notes to a physical paper notebook, and keeps Android and macOS synchronized directly through your Google account.

---

## Core Capabilities

### Android App (`app/`)
- **Hands-Free Voice & Earbud Capture**: Configurable wake-phrase listener (`"Hey Notepad"`), earbud media-button trigger, automatic music pause/resume (`AudioFocusRequest` + media key handling), far-field `VOICE_RECOGNITION` / Bluetooth SCO & BLE headset routing, and persistent 16 kHz mono PCM16 `.wav` audio recording with playback.
- **Cloud-First Transcription & Gemini 3 AI**: Prioritizes API-key-backed cloud transcription (`gemini-3.5-transcribe` / `gemini-3.5-flash` or optional OpenAI-compatible Whisper/Groq endpoints), retaining Android's native `SpeechRecognizer` as offline fallback.
- **Corner-Pull Pop-Up Notepad**: Pull diagonally inward from the bottom-left or bottom-right corner—inside the app, system-wide via optional overlay, over the lock screen (`setShowWhenLocked`), from Quick Settings, or via Android Assist gesture.
- **Explainable Two-Bucket Classification**: Every thought is sorted into **Daily Ritual** or **Milestone Reward** with an inspectable `ClassificationTrace` (engine, confidence, score bar, matched signals, reasoning summary, and audited manual overrides).
- **Daily Rituals & End-of-Day Check-In**: Track 1% daily habits, streaks, and run a 30-second evening review (`Followed` / `Partial` / `Missed`) that automatically advances linked milestone rewards.
- **Multimedia & External Text Ingestion**: Upload photos of physical notebook pages, videos, or pasted external/AI-extracted text. Gemini 3 analyzes uploaded media first (with offline ML Kit OCR fallback), and `DateAndPlacementResolver` anchors entries to any dates mentioned and links related existing thoughts.
- **Time Rhythm & Physical Notebook Bridge**: 24-hour capture distribution chart, notebook page reconciliation (`p. 20`), and one-tap export in Plain Text Digest (`.txt`), Structured Markdown (`.md`), and Full JSON (`.json`).

### macOS Companion App (`ScatterMasterMac/`)
- **Native SwiftUI Desktop Workbench**: 3-pane desktop layout (`Thought Stream`, `Ingest & OCR`, `Daily Rituals`, `Milestone Rewards`, `Rhythm & Bridge`) plus a **Menu Bar Quick Capture** popover.
- **Drag-and-Drop Multimedia Ingestion**: Drop notebook photos or videos, or paste images/text (`⌘V`) for Gemini 3 primary analysis with Apple Vision (`VNRecognizeTextRequest`) offline OCR fallback and date-aware placement.
- **Direct Google Account Sync**: OAuth 2.0 PKCE loopback (`127.0.0.1`) sync via Google Drive's hidden `appDataFolder` (`scattermaster_sync_v1.json`) with deterministic Last-Write-Wins + tombstone merging.
- **Light, Dark, & System Themes**: Dedicated theme switcher on both Android and macOS.

---

## Architecture Overview

```text
+-----------------------------------+          Google Drive (appDataFolder)         +-----------------------------------+
|          Android App              |   OAuth 2.0 PKCE (scattermaster_sync_v1.json)   |          macOS Companion          |
|-----------------------------------| <---------------------------------------------> |-----------------------------------|
| VoiceWakeService + AudioWavRecorder|                                                | ScatterMasterMac (SwiftUI)        |
| MusicFocusController + BT Router  |                                                | MenuBarExtra + 3-Pane Workbench   |
| CornerPullContainer / Overlay     |          Cloud-First AI & Media                 | Apple Vision OCR + AVFoundation   |
| CloudAudioTranscriber (Gemini 3)  | <---------------------------------------------> | Gemini 3 Classification & Vision  |
| Room SQLite + ClassificationTrace |         (Offline Heuristic Fallbacks)           | Local JSON Store + Core Tests     |
+-----------------------------------+                                                +-----------------------------------+
```

---

## Installation

### Installing on Android
1. Download the latest `app-debug.apk` (or release APK) from **GitHub Releases**, or build locally:
   ```bash
   ./gradlew assembleDebug
   ```
2. Install via USB or **Wireless ADB**:
   ```bash
   adb devices
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. Open **Capture, sync & theme** (tune icon in the top-right) to grant Microphone, Notification, and Bluetooth permissions, and optionally enter your Google AI Studio Gemini API key and Google OAuth Client ID.

### Installing on macOS (macOS 14+)
Option A — **Download / Package `ScatterMasterMac.app` Bundle**:
1. Download `ScatterMasterMac-macos.zip` from **GitHub Releases**, unzip it, and move `ScatterMasterMac.app` into `/Applications`.
2. Right-click `ScatterMasterMac.app` → **Open** on first launch if Gatekeeper prompts for an unsigned developer build.

Option B — **Build & Package from Source** (requires Swift 6 / Xcode Command Line Tools):
```bash
cd ScatterMasterMac
swift test
cd ..
./scripts/package_macos_app.sh
open dist/ScatterMasterMac.app
```
Or run directly via SwiftPM:
```bash
cd ScatterMasterMac && swift run ScatterMasterMac
```

---

## Setup & Sync Guide

See [docs/SETUP_AND_SYNC.md](docs/SETUP_AND_SYNC.md) for instructions on:
- Getting a Google AI Studio API key for Gemini 3 (`gemini-3.5-flash` and `gemini-3.5-transcribe`)
- Configuring optional OpenAI-compatible cloud transcription (Groq / OpenAI Whisper)
- Creating Google Cloud OAuth 2.0 Client IDs for Android and macOS Drive `appDataFolder` sync

## Development & Verification

- **Android tests, build, and lint**:
  ```bash
  ./gradlew testDebugUnitTest assembleDebug lintDebug
  ```
- **macOS tests and release build**:
  ```bash
  cd ScatterMasterMac && swift build -c release && swift test
  ```

## License

MIT — see [LICENSE](LICENSE).
