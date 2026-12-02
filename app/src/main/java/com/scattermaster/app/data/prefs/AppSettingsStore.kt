package com.scattermaster.app.data.prefs

import android.content.Context
import androidx.core.content.edit
import com.scattermaster.app.data.model.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val wakePhrase: String = "hey notepad",
    val voiceWakeEnabled: Boolean = false,
    val preferEarbudsMic: Boolean = true,
    val cloudEarbudRoutingPrimary: Boolean = true,
    val cloudTranscriptionPrimary: Boolean = true,
    val pauseMusicOnCapture: Boolean = true,
    val autoResumeMusicAfterCapture: Boolean = true,
    val keepCpuAwakeForVoice: Boolean = false,
    val lockScreenCaptureEnabled: Boolean = true,
    val cornerOverlayEnabled: Boolean = false,
    val leftCornerTriggerEnabled: Boolean = true,
    val rightCornerTriggerEnabled: Boolean = true,
    val cornerPullThresholdDp: Float = 56f,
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
)

class AppSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("scattermaster_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = AppSettings(
        themePreference = runCatching {
            ThemePreference.valueOf(prefs.getString("theme_preference", ThemePreference.SYSTEM.name)!!)
        }.getOrDefault(ThemePreference.SYSTEM),
        wakePhrase = prefs.getString("wake_phrase", "hey notepad") ?: "hey notepad",
        voiceWakeEnabled = prefs.getBoolean("voice_wake_enabled", false),
        preferEarbudsMic = prefs.getBoolean("prefer_earbuds_mic", true),
        cloudEarbudRoutingPrimary = prefs.getBoolean("cloud_earbud_routing_primary", true),
        cloudTranscriptionPrimary = prefs.getBoolean("cloud_transcription_primary", true),
        pauseMusicOnCapture = prefs.getBoolean("pause_music_on_capture", true),
        autoResumeMusicAfterCapture = prefs.getBoolean("auto_resume_music", true),
        keepCpuAwakeForVoice = prefs.getBoolean("keep_cpu_awake", false),
        lockScreenCaptureEnabled = prefs.getBoolean("lock_screen_capture", true),
        cornerOverlayEnabled = prefs.getBoolean("corner_overlay_enabled", false),
        leftCornerTriggerEnabled = prefs.getBoolean("left_corner_enabled", true),
        rightCornerTriggerEnabled = prefs.getBoolean("right_corner_enabled", true),
        cornerPullThresholdDp = prefs.getFloat("corner_pull_dp", 56f),
        geminiApiKey = prefs.getString("gemini_api_key", "") ?: "",
        geminiModel = prefs.getString("gemini_model", "gemini-3.5-flash") ?: "gemini-3.5-flash",
        geminiSttModel = prefs.getString("gemini_stt_model", "gemini-3.5-transcribe") ?: "gemini-3.5-transcribe",
        openAiSttBaseUrl = prefs.getString("openai_stt_base_url", "") ?: "",
        openAiSttApiKey = prefs.getString("openai_stt_api_key", "") ?: "",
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

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit {
            putString("theme_preference", next.themePreference.name)
            putString("wake_phrase", next.wakePhrase.trim().lowercase().ifBlank { "hey notepad" })
            putBoolean("voice_wake_enabled", next.voiceWakeEnabled)
            putBoolean("prefer_earbuds_mic", next.preferEarbudsMic)
            putBoolean("cloud_earbud_routing_primary", next.cloudEarbudRoutingPrimary)
            putBoolean("cloud_transcription_primary", next.cloudTranscriptionPrimary)
            putBoolean("pause_music_on_capture", next.pauseMusicOnCapture)
            putBoolean("auto_resume_music", next.autoResumeMusicAfterCapture)
            putBoolean("keep_cpu_awake", next.keepCpuAwakeForVoice)
            putBoolean("lock_screen_capture", next.lockScreenCaptureEnabled)
            putBoolean("corner_overlay_enabled", next.cornerOverlayEnabled)
            putBoolean("left_corner_enabled", next.leftCornerTriggerEnabled)
            putBoolean("right_corner_enabled", next.rightCornerTriggerEnabled)
            putFloat("corner_pull_dp", next.cornerPullThresholdDp)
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
