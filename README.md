# ScatterMaster (Pre-1.0 Feature Beta · `0.7.0-beta.1`)

**ScatterMaster** is currently in its **pre-1.0 feature / beta phase** (`0.7.0-beta.1` — formal `1.0.0` has not yet been released). It is a low-friction personal capture, habit, and reflection system for **Android** and **macOS** built around **scatterfocus** (intentional mind wandering) without interrupting flow.

On **Android**, it gives you a system-wide **Floating Capture Bubble**
(including over the lock screen when lit), **Digital Assistant corner swipe**,
and screen-on **`"Hey Notepad"`** voice trigger with on-demand **Local
Sherpa-ONNX** or **Cloud (Groq-recommended)** live transcription and a
**5-second editable review**. Every saved thought is evaluated by a separate
**AI Classification & Cross-Referencing Engine** that inspects surrounding
notes, Daily Rituals, and Milestone Rewards.

On **macOS**, **ScatterMasterMac** provides a native 3-pane workbench for
**capturing thoughts via Thought Studio (`⌘N`) + Spokenly (`NVIDIA Parakeet` on
Apple Silicon)**, running **Engine 2 AI Rewording & Classification**, inspecting
**Daily Rituals & Milestone Rewards**, exploring **Analytics (`Swift Charts`)**,
exporting date-filtered archives, and instant 2-way Wi-Fi / Google Drive sync.

---

## Core Capabilities

### Android App (`app/`)

- **Movable Floating Bubble (`ScatterAccessibilityService`)**: Works across home
  screen, third-party apps, and the lit lock screen
  (`TYPE_ACCESSIBILITY_OVERLAY`, zero idle mic battery drain), with static color
  states for armed/at-rest feedback.
- **Digital Assistant Swipe & Screen-On `"Hey Notepad"`**: Supports Android
  Default Digital Assistant (`ROLE_ASSISTANT`) bottom-corner swipe, full-screen
  edge glow, reliable BT SCO/A2DP audio cues, custom wake/stop commands, and
  screen-on listening that automatically pauses when locked.
- **No Premature Cutoff + 5-Second Review**: Pauses music cleanly
  (`MusicFocusController`), streams live transcript, and stops recording only
  when you tap **Stop & Review** or say your custom stop phrase. A 5-second
  editable review triggers AI Rewording + classification and saves transcript +
  `.wav`.
- **Engine 1 — Speech Transcription (Android Only)**: Multi-key cloud failover
  (Groq `whisper-large-v3-turbo` recommended, Gemini, OpenAI) plus curated
  on-device **Sherpa-ONNX** models. Kept strictly separate from macOS.
- **Engine 2 — AI Classification, Rewording & Cross-Referencing Engine**:
  Multi-key failover (Groq, Gemini, OpenAI, OpenRouter) + customizable decision
  prompt & bucket definitions synced across Android and macOS.
- **Engine 3 — Multimodal Photo & Video Ingestion**: Extracts handwriting/notes
  from photos and video clips (`Gemini Inline / Files API <= 2 GB`, plus **Groq
  / OpenAI / OpenRouter** 4-frame vision fused with audio track STT
  transcription) with clear diagnostics.

### macOS Companion App (`ScatterMasterMac/`)

- **Spokenly Dictation + Thought Recording Studio (`⌘N`)**: Built to pair with
  external **Spokenly** running the **NVIDIA Parakeet** model on Apple Silicon —
  dictate effortlessly into the Thought Stream or Thought Studio and polish with
  **Engine 2 AI Rewording (`MacRewordingEngine`)**.
- **Engine 2 & Engine 3 Multi-Key Parity**: Manage & sync full primary/backup
  key pools for AI classification/rewording and OCR/video vision (`AIza...`,
  `gsk_...`, `sk-...`, `sk-or-...`) right inside Mac Settings (`⌘,`). Engine 1
  is intentionally excluded on macOS.
- **Dedicated Analytics & Export (`⌘1–6`)**: Separate **Analytics**
  (`Swift Charts` breakdown, 14-day velocity, 24-hour circadian bars, KPIs, AI
  synthesis) and **Export** (`All`, `Last 30 Days`, `Last 7 Days`, `This Day`,
  `Previous Day`, `Custom Range` filters in `.json`, `.jsonl`, `.csv`, `.md`,
  `.txt`).
- **Instant 2-Way Auto-Sync**: Automatic Bonjour/NSD Wi-Fi peer discovery &
  immediate push (`<500 ms` debounced) between Android and macOS plus Google
  Drive AppData sync, with delete confirmation dialogs on both platforms.
- **Zero Placeholder Data**: Fresh slate out of the box on both Android and
  macOS.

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
