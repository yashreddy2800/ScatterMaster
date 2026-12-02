# Setup, Engines, and Cross-Device Sync Guide

ScatterMaster keeps **Speech Transcription** (Engine 1) and **AI Classification & Introspection** (Engine 2) cleanly separated so each uses the best key and model for its job.

---

## 1. Engine 1 — Voice Transcription (`"Hey Notepad"` & Floating Bubble on Android)

Open **Setup (`Tune` icon) → 1. Speech Transcription Engine**:

### Option A: Cloud Transcription (Single Key — Groq Recommended)
1. Paste your key (`gsk_...` from Groq, `AIza...` from Google Gemini, or `sk-...` from OpenAI) into **Paste Transcription API Key**.
2. Tap **Verify & Test Audio Transcription**. ScatterMaster generates and sends a real 16 kHz `.wav` probe to the audio endpoint.
3. The detected provider and model (`e.g., Groq · whisper-large-v3-turbo`) display **only after detection + audio test pass**; otherwise it reports `Not detected`.
4. Groq runs incremental chunked live previews during speech while simultaneously saving a full raw `.wav` recording until you tap **Stop & Review** or say **`"Stop Notepad"`**.

### Option B: Local On-Device Models (`Sherpa-ONNX`)
1. Switch to **Local On-Device** → **Browse All Offline Models**.
2. Filter by **True Streaming** (`Kroko`, `Streaming Zipformer`, `Streaming Paraformer`) or **Multilingual**, or tap **Refresh** to fetch live assets from `k2-fsa/sherpa-onnx` (`asr-models`).
3. Models download strictly on demand—zero weights are pre-bundled into the APK. Tap **Use Active** once downloaded.

---

## 2. Engine 2 — AI Classification & Cross-Referencing (Android & macOS)

### Cloud AI (Recommended Default)
1. In **Setup → 2. AI Judgment & Cross-Referencing Engine** (Android) or **Setup → AI Engine** (macOS), paste your **AI API Key** (Groq, Gemini, OpenAI, or OpenRouter).
2. Tap **Verify Key & Load Models** to auto-detect the provider, list live models from `/models`, and verify structured JSON inference.
3. Pick any model from the verified list. Every saved capture cross-references prior notes, adjacent future notes, topically related notes, Daily Rituals, and Milestone Rewards.

### Optional On-Device Local LLM (Android)
- Switch to **Local LLM (Opt.)** to use **System Gemini Nano** (ML Kit GenAI on supported AICore devices) or download `.litertlm` models (`Qwen 3 0.6B`, `Qwen 2.5 1.5B`, `Gemma 4 E2B`) on demand.
- Because LLMs require `0.75–3.1 GB` RAM temporarily during inference, ScatterMaster loads them on demand and closes the engine right after classifying so they do not starve Sherpa-ONNX.

---

## 3. System-Wide Triggers & Permissions (Android)
- **Floating Bubble (`ScatterAccessibilityService`)**: Displays a draggable capture bubble over all apps and the lit lock screen without reading screen content. Enable in **Android Settings → Accessibility → ScatterMaster**.
- **Digital Assistant Swipe**: Set ScatterMaster as **Default Digital Assistant** to open Quick Notepad with a bottom-corner swipe anywhere.
- **Screen-On `"Hey Notepad"`**: Listens while screen is on and pauses automatically when screen turns off.
- **Unrestricted Battery**: Recommended during the Guided Onboarding Wizard so Android OEM battery managers do not suspend the bubble or wake listener.

---

## 4. Google Account Sync (Android <-> macOS via OAuth 2.0 PKCE)
Both apps sync encrypted/private state via your own Google Drive `appDataFolder` (`scattermaster_sync_v1.json`) with Last-Write-Wins + tombstone merging:
1. Create a Google Cloud project and enable **Google Drive API** with scope `https://www.googleapis.com/auth/drive.appdata`.
2. Create an **Android OAuth Client ID** (`com.scattermaster.app`, redirect `com.scattermaster.app://oauth2redirect`) and a **Desktop App OAuth Client ID** for macOS.
3. Paste each Client ID in **Google Account Sync** and tap **Connect Google Account**.
