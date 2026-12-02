package com.scattermaster.app.data.prefs

import android.content.Context
import androidx.core.content.edit
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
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
    val wakeListenMode: WakeListenMode = WakeListenMode.TIMED_SESSION,
    val timedWakeDurationMinutes: Int = 45,
    val timedWakeEndsAtEpochMs: Long = 0L,
    val floatingBubbleEnabled: Boolean = true,
    val floatingBubbleSizeDp: Float = 52f,
    val floatingBubbleStyle: FloatingBubbleStyle = FloatingBubbleStyle.ORB_HALO,
    val shakePhoneToWakeBubble: Boolean = true,
    val assistantSwipeEnabled: Boolean = true,
    val preferEarbudsMic: Boolean = true,
    val cloudEarbudRoutingPrimary: Boolean = true,
    val pauseMusicOnCapture: Boolean = true,
    val autoResumeMusicAfterCapture: Boolean = true,
    val keepCpuAwakeForVoice: Boolean = false,
    val lockScreenCaptureEnabled: Boolean = true,
    // Discontinued in v1.5.0: bottom-corner pulls remain permanently disabled.
    val cornerOverlayEnabled: Boolean = false,
    val leftCornerTriggerEnabled: Boolean = false,
    val rightCornerTriggerEnabled: Boolean = false,
    val cornerPullThresholdDp: Float = 56f,
    val designPreset: DesignPreset = DesignPreset.MATERIAL_YOU,
    val rewordingEnabled: Boolean = true,
    val rewordingCustomPrompt: String = "",
    val picovoiceAccessKey: String = "",
    val picovoiceVerified: Boolean = false,
    val picovoiceVerifyStatus: String = "Not tested",
    val autoSyncOnCapture: Boolean = true,
    val periodicSyncEnabled: Boolean = true,
    val lanSyncEnabled: Boolean = false,
    val lanPeerEndpoint: String = "",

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
            wakeListenMode = runCatching {
                WakeListenMode.valueOf(prefs.getString("wake_listen_mode", WakeListenMode.TIMED_SESSION.name)!!)
            }.getOrDefault(WakeListenMode.TIMED_SESSION),
            timedWakeDurationMinutes = prefs.getInt("timed_wake_duration_min", 45).coerceIn(10, 180),
            timedWakeEndsAtEpochMs = prefs.getLong("timed_wake_ends_at_ms", 0L),
            floatingBubbleEnabled = prefs.getBoolean("floating_bubble_enabled", true),
            floatingBubbleSizeDp = prefs.getFloat("floating_bubble_size_dp", 52f).coerceIn(36f, 72f),
            floatingBubbleStyle = runCatching {
                FloatingBubbleStyle.valueOf(prefs.getString("floating_bubble_style", FloatingBubbleStyle.ORB_HALO.name)!!)
            }.getOrDefault(FloatingBubbleStyle.ORB_HALO),
            shakePhoneToWakeBubble = prefs.getBoolean("shake_phone_to_wake_bubble", true),
            assistantSwipeEnabled = prefs.getBoolean("assistant_swipe_enabled", true),
            preferEarbudsMic = prefs.getBoolean("prefer_earbuds_mic", true),
            cloudEarbudRoutingPrimary = prefs.getBoolean("cloud_earbud_routing_primary", true),
            pauseMusicOnCapture = prefs.getBoolean("pause_music_on_capture", true),
            autoResumeMusicAfterCapture = prefs.getBoolean("auto_resume_music", true),
            keepCpuAwakeForVoice = prefs.getBoolean("keep_cpu_awake", false),
            lockScreenCaptureEnabled = prefs.getBoolean("lock_screen_capture", true),
            cornerOverlayEnabled = false,
            leftCornerTriggerEnabled = false,
            rightCornerTriggerEnabled = false,
            cornerPullThresholdDp = prefs.getFloat("corner_pull_dp", 56f),
            designPreset = runCatching {
                DesignPreset.valueOf(prefs.getString("design_preset", DesignPreset.MATERIAL_YOU.name)!!)
            }.getOrDefault(DesignPreset.MATERIAL_YOU),
            rewordingEnabled = prefs.getBoolean("rewording_enabled", true),
            rewordingCustomPrompt = prefs.getString("rewording_custom_prompt", "") ?: "",
            picovoiceAccessKey = prefs.getString("picovoice_access_key", "") ?: "",
            picovoiceVerified = prefs.getBoolean("picovoice_verified", false),
            picovoiceVerifyStatus = prefs.getString("picovoice_verify_status", "Not tested") ?: "Not tested",
            autoSyncOnCapture = prefs.getBoolean("auto_sync_on_capture", true),
            periodicSyncEnabled = prefs.getBoolean("periodic_sync_enabled", true),
            lanSyncEnabled = prefs.getBoolean("lan_sync_enabled", false),
            lanPeerEndpoint = prefs.getString("lan_peer_endpoint", "") ?: "",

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
            putString("wake_listen_mode", next.wakeListenMode.name)
            putInt("timed_wake_duration_min", next.timedWakeDurationMinutes.coerceIn(10, 180))
            putLong("timed_wake_ends_at_ms", next.timedWakeEndsAtEpochMs)
            putBoolean("floating_bubble_enabled", next.floatingBubbleEnabled)
            putFloat("floating_bubble_size_dp", next.floatingBubbleSizeDp.coerceIn(36f, 72f))
            putString("floating_bubble_style", next.floatingBubbleStyle.name)
            putBoolean("shake_phone_to_wake_bubble", next.shakePhoneToWakeBubble)
            putBoolean("assistant_swipe_enabled", next.assistantSwipeEnabled)
            putBoolean("prefer_earbuds_mic", next.preferEarbudsMic)
            putBoolean("cloud_earbud_routing_primary", next.cloudEarbudRoutingPrimary)
            putBoolean("pause_music_on_capture", next.pauseMusicOnCapture)
            putBoolean("auto_resume_music", next.autoResumeMusicAfterCapture)
            putBoolean("keep_cpu_awake", next.keepCpuAwakeForVoice)
            putBoolean("lock_screen_capture", next.lockScreenCaptureEnabled)
            putBoolean("corner_overlay_enabled", false)
            putBoolean("left_corner_enabled", false)
            putBoolean("right_corner_enabled", false)
            putFloat("corner_pull_dp", next.cornerPullThresholdDp)
            putString("design_preset", next.designPreset.name)
            putBoolean("rewording_enabled", next.rewordingEnabled)
            putString("rewording_custom_prompt", next.rewordingCustomPrompt.trim())
            putString("picovoice_access_key", next.picovoiceAccessKey.trim())
            putBoolean("picovoice_verified", next.picovoiceVerified)
            putString("picovoice_verify_status", next.picovoiceVerifyStatus)
            putBoolean("auto_sync_on_capture", next.autoSyncOnCapture)
            putBoolean("periodic_sync_enabled", next.periodicSyncEnabled)
            putBoolean("lan_sync_enabled", next.lanSyncEnabled)
            putString("lan_peer_endpoint", next.lanPeerEndpoint.trim())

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
