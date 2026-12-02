# Setup, Cloud AI, and Cross-Device Sync Guide

## 1. Gemini 3 API Key (Cloud Transcription, Classification & Multimodal Analysis)
1. Visit Google AI Studio and create an API key.
2. In **ScatterMaster (Android)** → tap the **Tune** icon → **Gemini 3 AI & cloud speech transcription**:
   - Paste your Gemini API key (stored locally in `SharedPreferences`).
   - Default multimodal/chat model: `gemini-3.5-flash`
   - Default cloud STT model: `gemini-3.5-transcribe`
   - Keep **Cloud-first audio transcription (primary)** and **Prefer connected earbuds (cloud-first primary)** enabled.
3. In **ScatterMasterMac** → **Setup / Sync & Settings**:
   - Paste the same Gemini API key and choose `gemini-3.5-flash`.

### Optional OpenAI-Compatible Cloud STT (Groq / OpenAI / Custom)
If you prefer Whisper-compatible cloud transcription alongside Gemini 3 classification:
- Set **Optional OpenAI-compat STT base URL** (for example `https://api.groq.com/openai/v1` or `https://api.openai.com/v1`), add your key, and choose a model such as `whisper-large-v3-turbo` or `gpt-transcribe`.
- When both keys are absent or offline, Android automatically falls back to `SpeechRecognizer` and on-device heuristic classification + ML Kit / Apple Vision OCR.

---

## 2. Google Account Sync (Android <-> macOS via OAuth 2.0 PKCE)
Both apps sync through your own Google Drive hidden `appDataFolder` (`scattermaster_sync_v1.json`) with zero external backend server.

1. Open [Google Cloud Console](https://console.cloud.google.com/), select or create a project, and enable the **Google Drive API**.
2. Configure the **OAuth Consent Screen** (External, Testing mode; add your Google email as a Test User, and add scope `https://www.googleapis.com/auth/drive.appdata`).
3. Create **two OAuth 2.0 Client IDs**:
   - **Android Client ID**:
     - Package name: `com.scattermaster.app`
     - SHA-1 fingerprint of your debug/release signing certificate (`./gradlew signingReport`)
     - Redirect URI handled by app: `com.scattermaster.app://oauth2redirect`
   - **Desktop App Client ID** (for `ScatterMasterMac`):
     - Uses automatic localhost loopback (`http://127.0.0.1:<port>/oauth2callback`).
4. Paste each Client ID into the respective app's **Google Account sync** section and tap **Connect Google Account**.

---

## 3. Android Permissions & Lock-Screen Tips
- **Microphone & Bluetooth Connect**: Required for hands-free `"Hey Notepad"` wake listening, raw `.wav` recording, and Bluetooth earbud SCO/BLE routing.
- **Notifications**: Required for the foreground voice service notification and lock-screen **Quick Capture** action button.
- **Draw Over Other Apps (`SYSTEM_ALERT_WINDOW`)**: Optional; enables bottom-left and bottom-right corner pull handles over any app.
- **Quick Settings Tile**: Add **Quick Thought** from your Android Quick Settings editor for one-tap capture from the shade or lock screen.
