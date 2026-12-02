# Setup, Engines & Cross-Device Sync Guide

ScatterMaster keeps **Speech Transcription** (Engine 1, Android only), **AI Judgment & Rewording** (Engine 2, Android + macOS), and **Vision Ingestion** (Engine 3, Android + macOS) cleanly separated so each engine uses the optimal key and provider.

---

## 1. Engine 1 — Voice Transcription (Android Only)

Open **Setup (`Tune` icon) → Speech Engine**:

- **Cloud Transcription (Multi-Key Failover — Groq Recommended)**:
  - Paste one or more keys (`gsk_...` from Groq, `AIza...` from Gemini, or `sk-...` from OpenAI).
  - Tap **Verify & Test Audio Transcription** to run a live 16 kHz `.wav` audio probe. Backup keys rotate automatically on rate limits or errors.
- **Local On-Device (`Sherpa-ONNX`)**:
  - Browse curated models in **Local Model Catalog** (zero weights pre-bundled in the APK) or refresh live releases from `k2-fsa/sherpa-onnx`, then download on demand.
- **Custom Wake & Stop Phrases**:
  - Edit comma-separated wake phrases (e.g., `hey notepad, hey notebook`) and stop phrases (`stop notepad, stop notebook`) directly in Setup.
- **macOS Note**: Engine 1 is intentionally excluded on macOS. Use **Spokenly** running **NVIDIA Parakeet** on Apple Silicon to dictate directly into **Thought Stream** or **Thought Studio (`⌘N`)**.

---

## 2. Engine 2 — AI Classification, Copy-Editing & Cross-Referencing (Android & macOS)

Open **Setup → AI Engine** (Android) or **Settings (`⌘,`) → AI & Prompt** (macOS):

- **Cloud AI (Recommended)**: Paste one or more API keys (`gsk_...`, `AIza...`, `sk-...`, or `sk-or-...`), verify live models from `/models`, and choose your preferred model.
- **Synced Settings & Prompts**: Engine 2 keys, AI copy-editing (`Rewording`) toggles/instructions, and customizable category definitions (`Daily Ritual`, `Milestone Reward`, `High-Value Ideas`, `Gratitude`, `Others`) stay synced across Android and macOS.
- **Optional Local LLM (Android)**: Under Engine 2 on Android, you can optionally choose **System Gemini Nano** (AICore) or download on-demand `.litertlm` models (`LiteRT-LM`).

---

## 3. Engine 3 — Multimodal Photo & Video Ingestion (Android & macOS)

- Paste dedicated Vision keys (`AIza...`, `gsk_...`, `sk-...`, `sk-or-...`) or let Engine 3 inherit your Engine 2 keys automatically.
- **Photos**: Analyzed via Gemini Vision or Groq/OpenRouter/OpenAI Vision, with offline ML Kit (Android) / Apple Vision (macOS) OCR fallback.
- **Videos**: Analyzed natively via Gemini (`<= 14 MB` inline or `<= 2 GB` Gemini Files API on Android), or via 4 sampled keyframes (combined with extracted audio-track STT on Android) for non-Gemini keys.

---

## 4. Pasting Multi-Date Physical Notebook Notes

In **Quick Notepad** / **Ingest** (Android) or **Thought Stream** / **Thought Studio (`⌘N`)** / **Ingest** (macOS), pasting text structured with `Date: DD/MM/YY` headers and top-level numbered pointers (`1.`, `2.`, ...) automatically:
- Splits each numbered pointer into an individual note (keeping indented/lettered sub-bullets `a.`, `b.`, `-` inside their parent point),
- Anchors each note to its date (`YYYY-MM-DD`) while leaving time unclassified (`Time Unclassified`),
- Tags each note with `Physical note` and classifies it via Engine 2.

---

## 5. Android Triggers & Permissions

- **Floating Bubble (`ScatterAccessibilityService`)**: Movable capture bubble active across apps and the lit lock screen. Enable in **Android Settings → Accessibility → ScatterMaster**.
- **Digital Assistant Swipe**: Set ScatterMaster as **Default Digital Assistant** to trigger capture with bottom-corner swipe + screen-edge glow.
- **Wake Listener (`VoiceWakeService`)**: Supports `Timed Session`, `Earbuds Auto-Arm`, `24/7 Always-Armed`, and `Screen-On Only` modes.
- **Corner Handles (`EdgeGestureOverlayService`) & Quick Tiles**: Optional bottom-corner pull overlay (`Display over other apps`) and notification-shade tiles.

---

## 6. Cross-Device Auto-Sync (Wi-Fi LAN + Google Drive AppData)

- **Zero-Paste Wi-Fi LAN Sync**: Both apps advertise and discover each other automatically on the same Wi-Fi (`_scattermaster._tcp.` port `8765` on macOS, `_scattermaster-android._tcp.` port `8766` on Android) and auto-push edits, captures, and deletions.
- **Google Drive AppData Sync**:
  1. Enable **Google Drive API** (`https://www.googleapis.com/auth/drive.appdata`) in Google Cloud Console.
  2. Configure an **Android OAuth Client ID** (`com.scattermaster.app`, redirect `com.scattermaster.app://oauth2redirect`) and/or a **Desktop App OAuth Client ID** for macOS (`~/.scattermaster/oauth.local.json` or Mac Settings).
  3. Sign in with Google on both devices for encrypted private `appDataFolder` sync (`scattermaster_sync_v1.json`) with tombstone deletions and Engine 2/3 key-pool union merging.
