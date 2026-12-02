# ScatterMaster

**ScatterMaster** is a low-friction personal capture, habit, and reflection system for **Android** and **macOS** built around **scatterfocus** (intentional mind wandering) without interrupting flow.

On **Android**, it gives you a system-wide **Floating Capture Bubble** (including over the lock screen when lit), **Digital Assistant corner swipe**, and screen-on **`"Hey Notepad"`** voice trigger with on-demand **Local Sherpa-ONNX** or **Cloud (Groq-recommended)** live transcription and a **5-second editable review**. Every saved thought is evaluated by a separate **AI Classification & Cross-Referencing Engine** that inspects surrounding notes, Daily Rituals, and Milestone Rewards.

On **macOS**, **ScatterMasterMac** provides a quiet 3-pane workspace purely for **reviewing synced thoughts**, tracking **Daily Rituals & Milestone Rewards**, reconciling into your physical notebook, and running AI introspection.

---

## Core Capabilities

### Android App (`app/`)
- **Movable Floating Bubble (`ScatterAccessibilityService`)**: Works across home screen, third-party apps, and the lit lock screen (`TYPE_ACCESSIBILITY_OVERLAY`, zero idle mic battery drain).
- **Digital Assistant Swipe & Screen-On `"Hey Notepad"`**: Supports Android Default Digital Assistant (`ROLE_ASSISTANT`) bottom-corner swipe, optional bottom-edge strips, and screen-on `"Hey Notepad"` listening that automatically pauses when locked.
- **No Premature Cutoff + 5-Second Review**: Automatically pauses music (`MusicFocusController`), streams live transcript, and stops recording **only** when you tap **Stop & Review** or say **`"Stop Notepad"`**. After stopping, a 5-second editable review (DictateKeyboard-compatible) pauses if you edit, then triggers AI classification and saves transcript + `.wav`.
- **DictateKeyboard-Clean In-App Typing**: Inside the app, Quick Notepad auto-focuses cleanly with no competing internal mic bar so you can use DictateKeyboard's floating voice button effortlessly.
- **Engine 1 — Speech Transcription (`"Hey Notepad"` & Bubble)**:
  - **Cloud Transcription Mode**: Single pasted key (`gsk_...` Groq recommended, Gemini, OpenAI) auto-detected and verified with a genuine 16 kHz `.wav` audio probe; displays provider/model **only after audio verification succeeds** (otherwise `Not detected`).
  - **Local On-Device Catalog (`Sherpa-ONNX` 1.13.3 + `ONNX Runtime`)**: Zero pre-bundled weights. Browse 27 curated models (Kroko Streaming, Streaming Zipformer/Paraformer, Moonshine, Parakeet TDT 0.6B/110M, Canary, SenseVoice, Dolphin, Whisper INT8) plus live refresh from `k2-fsa/sherpa-onnx` Releases (`asr-models`). Every card displays Name & Engine, Speed Rating, Accuracy Rating, `True Streaming: Yes/No`, Size, `Multilingual: Yes/No`, and Quantization / Install status.
- **Engine 2 — Separate AI Classification & Cross-Referencing Engine**:
  - **Cloud AI Mode (Recommended)**: Separate API key (Groq, Gemini, OpenAI, OpenRouter) with `/models` live model selector and verification check. Cross-references adjacent previous/forward timeline notes, topically matching notes, Daily Rituals, and Milestone Rewards (`ClassificationTrace.crossReferencedEntryIds`).
  - **Optional On-Demand Local LLM**: Supports System **Gemini Nano** (ML Kit GenAI / AICore) and on-demand `.litertlm` downloads (**LiteRT-LM**), loading only during classification and unloading immediately afterwards with explicit RAM/battery guidance.
- **Guided First-Launch Onboarding Wizard**: Walks sequentially through Mic/Notifications/Bluetooth, Accessibility Bubble, Display Over Apps & Unrestricted Battery, Digital Assistant role, and both Engines.

### macOS Companion App (`ScatterMasterMac/`)
- **Review & Reflection Workbench (No Voice Capture Engine on Mac)**: Native SwiftUI 3-pane layout (`Thought Stream`, `Ingest & OCR`, `Daily Rituals`, `Milestone Rewards`, `Rhythm & Bridge`) dedicated to reviewing synced mobile thoughts, managing habits & rewards, OCR/media ingestion, and AI cross-reference classification/introspection via the separate AI Engine API key + live model picker.
- **Zero Placeholder Data**: Fresh slate out of the box on both Android and macOS.

---

## Development & Verification

- **Android unit tests, APK build & lint**:
  ```bash
  ./gradlew testDebugUnitTest assembleDebug lintDebug
  ```
- **macOS tests & `.app` packaging**:
  ```bash
  cd ScatterMasterMac && swift test
  cd .. && ./scripts/package_macos_app.sh
  ```

## Documentation
- [Setup, Engines & Sync Guide](docs/SETUP_AND_SYNC.md)
- [Changelog](CHANGELOG.md)

## License
MIT — see [LICENSE](LICENSE).
