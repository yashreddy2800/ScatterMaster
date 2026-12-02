package com.scattermaster.app.data.prefs

import android.content.Context
import androidx.core.content.edit
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

data class AppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val wakePhrase: String = "hey notepad",
    val stopPhrase: String = "stop notepad",
    val voiceWakeEnabled: Boolean = false,
    val floatingBubbleEnabled: Boolean = true,
    val assistantSwipeEnabled: Boolean = true,
    val preferEarbudsMic: Boolean = true,
    val cloudEarbudRoutingPrimary: Boolean = true,
    val pauseMusicOnCapture: Boolean = true,
    val autoResumeMusicAfterCapture: Boolean = true,
    val keepCpuAwakeForVoice: Boolean = false,
    val lockScreenCaptureEnabled: Boolean = true,
    val cornerOverlayEnabled: Boolean = false,
    val leftCornerTriggerEnabled: Boolean = true,
    val rightCornerTriggerEnabled: Boolean = true,
    val cornerPullThresholdDp: Float = 56f,

    // Engine 1: Voice Transcription Mode (Android "Hey Notepad" & Floating Bubble only)
    val transcriptionMode: TranscriptionMode = TranscriptionMode.CLOUD_API,
    val transcriptionApiKey: String = "",
    val transcriptionDetectedProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
    val transcriptionDetectedModel: String = "",
    val transcriptionVerified: Boolean = false,
    val transcriptionVerifyStatus: String = "Not detected",
    val selectedLocalSttModelId: String = "",

    // Engine 2: Separate AI Classification & Cross-Referencing Engine
    val aiEngineMode: AiEngineMode = AiEngineMode.CLOUD_API,
    val aiApiKey: String = "",
    val aiDetectedProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
    val aiSelectedModel: String = "",
    val aiAvailableModels: List<String> = emptyList(),
    val aiVerified: Boolean = false,
    val aiVerifyStatus: String = "Not detected",

    // Optional On-Demand Local LLM settings
    val localLlmPreference: LocalLlmRuntimePreference = LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO,
    val selectedLocalLlmModelId: String = "qwen3-0.6b-int4",
    val localLlmVerified: Boolean = false,
    val localLlmVerifyStatus: String = "Not tested",

    // Legacy compatibility + Notebook / Drive sync
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash",
    val geminiSttModel: String = "gemini-3.5-transcribe",
    val openAiSttBaseUrl: String = "",
    val openAiSttApiKey: String = "",
    val openAiSttModel: String = "whisper-large-v3-turbo",
    val defaultNotebookPage: String = "p. 20",
    val googleClientId: String = "",
    val googleAccountEmail: String = "",
    val googleAccountName: String = "",
    val googleRefreshToken: String = "",
    val googleAccessToken: String = "",
    val googleAccessTokenExpiryMs: Long = 0L,
    val lastCloudSyncEpochMs: Long = 0L,
    val lastSyncStatus: String = "Not connected",
) {
    val cloudTranscriptionPrimary: Boolean
        get() = transcriptionMode == TranscriptionMode.CLOUD_API

    val hasAnyVerifiedAi: Boolean
        get() = when (aiEngineMode) {
            AiEngineMode.CLOUD_API -> aiVerified && aiApiKey.isNotBlank() && aiSelectedModel.isNotBlank()
            AiEngineMode.LOCAL_LLM -> localLlmVerified
        }
}

class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("scattermaster_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val legacyAiKey = prefs.getString("gemini_api_key", "") ?: ""
        val legacySttKey = prefs.getString("openai_stt_api_key", "") ?: ""
        val savedAiKey = (prefs.getString("ai_api_key", "") ?: "").ifBlank { legacyAiKey }
        val savedSttKey = (prefs.getString("transcription_api_key", "") ?: "").ifBlank { legacySttKey }
        val modelsJson = prefs.getString("ai_available_models", "[]") ?: "[]"
        val availableModels = runCatching { json.decodeFromString<List<String>>(modelsJson) }.getOrDefault(emptyList())

        return AppSettings(
            themePreference = runCatching {
                ThemePreference.valueOf(prefs.getString("theme_preference", ThemePreference.SYSTEM.name)!!)
            }.getOrDefault(ThemePreference.SYSTEM),
            onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
            wakePhrase = prefs.getString("wake_phrase", "hey notepad") ?: "hey notepad",
            stopPhrase = prefs.getString("stop_phrase", "stop notepad") ?: "stop notepad",
            voiceWakeEnabled = prefs.getBoolean("voice_wake_enabled", false),
            floatingBubbleEnabled = prefs.getBoolean("floating_bubble_enabled", true),
            assistantSwipeEnabled = prefs.getBoolean("assistant_swipe_enabled", true),
            preferEarbudsMic = prefs.getBoolean("prefer_earbuds_mic", true),
            cloudEarbudRoutingPrimary = prefs.getBoolean("cloud_earbud_routing_primary", true),
            pauseMusicOnCapture = prefs.getBoolean("pause_music_on_capture", true),
            autoResumeMusicAfterCapture = prefs.getBoolean("auto_resume_music", true),
            keepCpuAwakeForVoice = prefs.getBoolean("keep_cpu_awake", false),
            lockScreenCaptureEnabled = prefs.getBoolean("lock_screen_capture", true),
            cornerOverlayEnabled = prefs.getBoolean("corner_overlay_enabled", false),
            leftCornerTriggerEnabled = prefs.getBoolean("left_corner_enabled", true),
            rightCornerTriggerEnabled = prefs.getBoolean("right_corner_enabled", true),
            cornerPullThresholdDp = prefs.getFloat("corner_pull_dp", 56f),

            transcriptionMode = runCatching {
                TranscriptionMode.valueOf(prefs.getString("transcription_mode", TranscriptionMode.CLOUD_API.name)!!)
            }.getOrDefault(TranscriptionMode.CLOUD_API),
            transcriptionApiKey = savedSttKey,
            transcriptionDetectedProvider = runCatching {
                DetectedApiProvider.valueOf(prefs.getString("transcription_detected_provider", DetectedApiProvider.UNKNOWN.name)!!)
            }.getOrDefault(DetectedApiProvider.UNKNOWN),
            transcriptionDetectedModel = prefs.getString("transcription_detected_model", "") ?: "",
            transcriptionVerified = prefs.getBoolean("transcription_verified", false),
            transcriptionVerifyStatus = prefs.getString("transcription_verify_status", "Not detected") ?: "Not detected",
            selectedLocalSttModelId = prefs.getString("selected_local_stt_model_id", "") ?: "",

            aiEngineMode = runCatching {
                AiEngineMode.valueOf(prefs.getString("ai_engine_mode", AiEngineMode.CLOUD_API.name)!!)
            }.getOrDefault(AiEngineMode.CLOUD_API),
            aiApiKey = savedAiKey,
            aiDetectedProvider = runCatching {
                DetectedApiProvider.valueOf(prefs.getString("ai_detected_provider", DetectedApiProvider.UNKNOWN.name)!!)
            }.getOrDefault(DetectedApiProvider.UNKNOWN),
            aiSelectedModel = prefs.getString("ai_selected_model", "") ?: "",
            aiAvailableModels = availableModels,
            aiVerified = prefs.getBoolean("ai_verified", false),
            aiVerifyStatus = prefs.getString("ai_verify_status", "Not detected") ?: "Not detected",

            localLlmPreference = runCatching {
                LocalLlmRuntimePreference.valueOf(
                    prefs.getString("local_llm_preference", LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO.name)!!,
                )
            }.getOrDefault(LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO),
            selectedLocalLlmModelId = prefs.getString("selected_local_llm_model_id", "qwen3-0.6b-int4") ?: "qwen3-0.6b-int4",
            localLlmVerified = prefs.getBoolean("local_llm_verified", false),
            localLlmVerifyStatus = prefs.getString("local_llm_verify_status", "Not tested") ?: "Not tested",

            geminiApiKey = legacyAiKey,
            geminiModel = prefs.getString("gemini_model", "gemini-3.5-flash") ?: "gemini-3.5-flash",
            geminiSttModel = prefs.getString("gemini_stt_model", "gemini-3.5-transcribe") ?: "gemini-3.5-transcribe",
            openAiSttBaseUrl = prefs.getString("openai_stt_base_url", "") ?: "",
            openAiSttApiKey = legacySttKey,
            openAiSttModel = prefs.getString("openai_stt_model", "whisper-large-v3-turbo") ?: "whisper-large-v3-turbo",
            defaultNotebookPage = prefs.getString("default_notebook_page", "p. 20") ?: "p. 20",
            googleClientId = prefs.getString("google_client_id", "") ?: "",
            googleAccountEmail = prefs.getString("google_account_email", "") ?: "",
            googleAccountName = prefs.getString("google_account_name", "") ?: "",
            googleRefreshToken = prefs.getString("google_refresh_token", "") ?: "",
            googleAccessToken = prefs.getString("google_access_token", "") ?: "",
            googleAccessTokenExpiryMs = prefs.getLong("google_token_expiry", 0L),
            lastCloudSyncEpochMs = prefs.getLong("last_cloud_sync", 0L),
            lastSyncStatus = prefs.getString("last_sync_status", "Not connected") ?: "Not connected",
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit {
            putString("theme_preference", next.themePreference.name)
            putBoolean("onboarding_completed", next.onboardingCompleted)
            putString("wake_phrase", next.wakePhrase.trim().lowercase().ifBlank { "hey notepad" })
            putString("stop_phrase", next.stopPhrase.trim().lowercase().ifBlank { "stop notepad" })
            putBoolean("voice_wake_enabled", next.voiceWakeEnabled)
            putBoolean("floating_bubble_enabled", next.floatingBubbleEnabled)
            putBoolean("assistant_swipe_enabled", next.assistantSwipeEnabled)
            putBoolean("prefer_earbuds_mic", next.preferEarbudsMic)
            putBoolean("cloud_earbud_routing_primary", next.cloudEarbudRoutingPrimary)
            putBoolean("pause_music_on_capture", next.pauseMusicOnCapture)
            putBoolean("auto_resume_music", next.autoResumeMusicAfterCapture)
            putBoolean("keep_cpu_awake", next.keepCpuAwakeForVoice)
            putBoolean("lock_screen_capture", next.lockScreenCaptureEnabled)
            putBoolean("corner_overlay_enabled", next.cornerOverlayEnabled)
            putBoolean("left_corner_enabled", next.leftCornerTriggerEnabled)
            putBoolean("right_corner_enabled", next.rightCornerTriggerEnabled)
            putFloat("corner_pull_dp", next.cornerPullThresholdDp)

            putString("transcription_mode", next.transcriptionMode.name)
            putString("transcription_api_key", next.transcriptionApiKey.trim())
            putString("transcription_detected_provider", next.transcriptionDetectedProvider.name)
            putString("transcription_detected_model", next.transcriptionDetectedModel.trim())
            putBoolean("transcription_verified", next.transcriptionVerified)
            putString("transcription_verify_status", next.transcriptionVerifyStatus)
            putString("selected_local_stt_model_id", next.selectedLocalSttModelId)

            putString("ai_engine_mode", next.aiEngineMode.name)
            putString("ai_api_key", next.aiApiKey.trim())
            putString("ai_detected_provider", next.aiDetectedProvider.name)
            putString("ai_selected_model", next.aiSelectedModel.trim())
            putString("ai_available_models", json.encodeToString(next.aiAvailableModels))
            putBoolean("ai_verified", next.aiVerified)
            putString("ai_verify_status", next.aiVerifyStatus)

            putString("local_llm_preference", next.localLlmPreference.name)
            putString("selected_local_llm_model_id", next.selectedLocalLlmModelId)
            putBoolean("local_llm_verified", next.localLlmVerified)
            putString("local_llm_verify_status", next.localLlmVerifyStatus)

            putString("gemini_api_key", next.geminiApiKey.trim())
            putString("gemini_model", next.geminiModel.trim().ifBlank { "gemini-3.5-flash" })
            putString("gemini_stt_model", next.geminiSttModel.trim().ifBlank { "gemini-3.5-transcribe" })
            putString("openai_stt_base_url", next.openAiSttBaseUrl.trim())
            putString("openai_stt_api_key", next.openAiSttApiKey.trim())
            putString("openai_stt_model", next.openAiSttModel.trim().ifBlank { "whisper-large-v3-turbo" })
            putString("default_notebook_page", next.defaultNotebookPage.trim())
            putString("google_client_id", next.googleClientId.trim())
            putString("google_account_email", next.googleAccountEmail)
            putString("google_account_name", next.googleAccountName)
            putString("google_refresh_token", next.googleRefreshToken)
            putString("google_access_token", next.googleAccessToken)
            putLong("google_token_expiry", next.googleAccessTokenExpiryMs)
            putLong("last_cloud_sync", next.lastCloudSyncEpochMs)
            putString("last_sync_status", next.lastSyncStatus)
        }
    }
}
