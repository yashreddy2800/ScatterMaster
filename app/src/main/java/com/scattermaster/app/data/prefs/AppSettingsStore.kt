package com.scattermaster.app.data.prefs

import android.content.Context
import androidx.core.content.edit
import com.scattermaster.app.BuildConfig
import com.scattermaster.app.ai.DecisionPromptConfig
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.data.model.HapticIntensity
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.model.WakeTonePreset
import com.scattermaster.app.sync.SyncedUserSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

data class AppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val wakePhrase: String = "hey notepad, hey notebook",
    val stopPhrase: String = "stop notepad, stop notebook",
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
    val autoWakeOnBluetoothConnect: Boolean = true,
    val autoDisconnectOnBluetoothOff: Boolean = true,
    val useBluetoothScoForWakeMic: Boolean = false,
    val wakeTonePreset: WakeTonePreset = WakeTonePreset.ASSISTANT_BLOOM,
    val vadSensitivityLevel: Float = 0.55f,
    val cloudEarbudRoutingPrimary: Boolean = true,
    val settingsUpdatedAtEpochMs: Long = 0L,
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
    val hapticOnDictationStartStop: Boolean = true,
    val hapticIntensity: HapticIntensity = HapticIntensity.CRISP,
    val autoSaveHandsFreeEnabled: Boolean = true,
    val autoSyncOnCapture: Boolean = true,
    val periodicSyncEnabled: Boolean = true,
    val lanSyncEnabled: Boolean = false,
    val lanPeerEndpoint: String = "",

    // Engine 1: Voice Transcription Mode (multi-key failover supported)
    val transcriptionMode: TranscriptionMode = TranscriptionMode.CLOUD_API,
    val transcriptionApiKey: String = "",
    val transcriptionApiKeys: List<String> = emptyList(),
    val transcriptionDetectedProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
    val transcriptionDetectedModel: String = "",
    val transcriptionVerified: Boolean = false,
    val transcriptionVerifyStatus: String = "Not detected",
    val selectedLocalSttModelId: String = "",

    // Engine 2: AI Rewording, 4-Bucket Judgment & Cross-Referencing (multi-key failover supported)
    val aiEngineMode: AiEngineMode = AiEngineMode.CLOUD_API,
    val aiApiKey: String = "",
    val aiApiKeys: List<String> = emptyList(),
    val aiDetectedProvider: DetectedApiProvider = DetectedApiProvider.UNKNOWN,
    val aiSelectedModel: String = "",
    val aiAvailableModels: List<String> = emptyList(),
    val aiVerified: Boolean = false,
    val aiVerifyStatus: String = "Not detected",

    // Engine 3: Physical Notebook Photo OCR & Video Processing (multi-key failover supported)
    val visionApiKeys: List<String> = emptyList(),
    val visionVerified: Boolean = false,
    val visionVerifyStatus: String = "Uses Engine 2 / Vision keys",

    // Optional On-Demand Local LLM settings
    val localLlmPreference: LocalLlmRuntimePreference = LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO,
    val selectedLocalLlmModelId: String = "qwen3-0.6b-int4",
    val localLlmVerified: Boolean = false,
    val localLlmVerifyStatus: String = "Not tested",

    // Legacy compatibility + Notebook / Drive sync
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    val geminiSttModel: String = "gemini-2.5-flash",
    val openAiSttBaseUrl: String = "",
    val openAiSttApiKey: String = "",
    val openAiSttModel: String = "whisper-large-v3-turbo",
    val defaultNotebookPage: String = "",
    val googleClientId: String = "",
    val googleAccountEmail: String = "",
    val googleAccountName: String = "",
    val googleRefreshToken: String = "",
    val googleAccessToken: String = "",
    val googleAccessTokenExpiryMs: Long = 0L,
    val lastCloudSyncEpochMs: Long = 0L,
    val lastSyncStatus: String = "Not connected",

    // Engine 2: User-viewable & editable AI decision prompt & personal bucket meanings
    val decisionPromptTemplate: String = DecisionPromptConfig.DEFAULT_PROMPT_TEMPLATE,
    val dailyRitualDefinition: String = DecisionPromptConfig.DEFAULT_DAILY_RITUAL_DEF,
    val milestoneRewardDefinition: String = DecisionPromptConfig.DEFAULT_MILESTONE_REWARD_DEF,
    val highValueIdeasDefinition: String = DecisionPromptConfig.DEFAULT_HIGH_VALUE_IDEAS_DEF,
    val gratitudeDefinition: String = DecisionPromptConfig.DEFAULT_GRATITUDE_DEF,
    val othersDefinition: String = DecisionPromptConfig.DEFAULT_OTHERS_DEF,
) {
    val cloudTranscriptionPrimary: Boolean
        get() = transcriptionMode == TranscriptionMode.CLOUD_API

    val hasAnyVerifiedAi: Boolean
        get() = when (aiEngineMode) {
            AiEngineMode.CLOUD_API -> (aiVerified && (aiApiKey.isNotBlank() || aiApiKeys.isNotEmpty())) && aiSelectedModel.isNotBlank()
            AiEngineMode.LOCAL_LLM -> localLlmVerified
        }

    fun effectiveTranscriptionKeys(): List<String> =
        (listOf(transcriptionApiKey) + transcriptionApiKeys)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun effectiveAiKeys(): List<String> =
        (listOf(aiApiKey) + aiApiKeys + listOf(geminiApiKey))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun effectiveVisionKeys(): List<String> =
        (visionApiKeys + listOf(aiApiKey) + aiApiKeys + listOf(geminiApiKey, transcriptionApiKey) + transcriptionApiKeys)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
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
        val savedSttKeys = runCatching {
            json.decodeFromString<List<String>>(prefs.getString("transcription_api_keys", "[]") ?: "[]")
        }.getOrDefault(emptyList()).filter { it.isNotBlank() }.ifEmpty {
            listOfNotNull(savedSttKey.takeIf { it.isNotBlank() })
        }
        val savedAiKeys = runCatching {
            json.decodeFromString<List<String>>(prefs.getString("ai_api_keys", "[]") ?: "[]")
        }.getOrDefault(emptyList()).filter { it.isNotBlank() }.ifEmpty {
            listOfNotNull(savedAiKey.takeIf { it.isNotBlank() })
        }
        val savedVisionKeys = runCatching {
            json.decodeFromString<List<String>>(prefs.getString("vision_api_keys", "[]") ?: "[]")
        }.getOrDefault(emptyList()).filter { it.isNotBlank() }
        val savedLocalStt = (prefs.getString("selected_local_stt_model_id", "") ?: "").let { id ->
            if (id.startsWith("cheetah-")) "kroko-en" else id
        }

        return AppSettings(
            themePreference = runCatching {
                ThemePreference.valueOf(prefs.getString("theme_preference", ThemePreference.SYSTEM.name)!!)
            }.getOrDefault(ThemePreference.SYSTEM),
            onboardingCompleted = prefs.getBoolean("onboarding_completed", false),
            wakePhrase = prefs.getString("wake_phrase", "hey notepad, hey notebook") ?: "hey notepad, hey notebook",
            stopPhrase = prefs.getString("stop_phrase", "stop notepad, stop notebook") ?: "stop notepad, stop notebook",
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
            autoWakeOnBluetoothConnect = prefs.getBoolean("auto_wake_on_bluetooth_connect", true),
            autoDisconnectOnBluetoothOff = prefs.getBoolean("auto_disconnect_on_bluetooth_off", true),
            useBluetoothScoForWakeMic = prefs.getBoolean("use_bluetooth_sco_wake_mic", false),
            wakeTonePreset = runCatching {
                WakeTonePreset.valueOf(prefs.getString("wake_tone_preset", WakeTonePreset.ASSISTANT_BLOOM.name)!!)
            }.getOrDefault(WakeTonePreset.ASSISTANT_BLOOM),
            vadSensitivityLevel = prefs.getFloat("vad_sensitivity_level", 0.55f).coerceIn(0.1f, 0.95f),
            cloudEarbudRoutingPrimary = prefs.getBoolean("cloud_earbud_routing_primary", true),
            settingsUpdatedAtEpochMs = prefs.getLong("settings_updated_at_ms", 0L),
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
            hapticOnDictationStartStop = prefs.getBoolean("haptic_on_dictation_start_stop", true),
            hapticIntensity = runCatching {
                HapticIntensity.valueOf(prefs.getString("haptic_intensity", HapticIntensity.CRISP.name)!!)
            }.getOrDefault(HapticIntensity.CRISP),
            autoSaveHandsFreeEnabled = prefs.getBoolean("auto_save_hands_free", true),
            autoSyncOnCapture = prefs.getBoolean("auto_sync_on_capture", true),
            periodicSyncEnabled = prefs.getBoolean("periodic_sync_enabled", true),
            lanSyncEnabled = prefs.getBoolean("lan_sync_enabled", false),
            lanPeerEndpoint = prefs.getString("lan_peer_endpoint", "") ?: "",

            transcriptionMode = runCatching {
                TranscriptionMode.valueOf(prefs.getString("transcription_mode", TranscriptionMode.CLOUD_API.name)!!)
            }.getOrDefault(TranscriptionMode.CLOUD_API),
            transcriptionApiKey = savedSttKeys.firstOrNull().orEmpty(),
            transcriptionApiKeys = savedSttKeys,
            transcriptionDetectedProvider = runCatching {
                DetectedApiProvider.valueOf(prefs.getString("transcription_detected_provider", DetectedApiProvider.UNKNOWN.name)!!)
            }.getOrDefault(DetectedApiProvider.UNKNOWN),
            transcriptionDetectedModel = prefs.getString("transcription_detected_model", "") ?: "",
            transcriptionVerified = prefs.getBoolean("transcription_verified", false),
            transcriptionVerifyStatus = prefs.getString("transcription_verify_status", "Not detected") ?: "Not detected",
            selectedLocalSttModelId = savedLocalStt,

            aiEngineMode = runCatching {
                AiEngineMode.valueOf(prefs.getString("ai_engine_mode", AiEngineMode.CLOUD_API.name)!!)
            }.getOrDefault(AiEngineMode.CLOUD_API),
            aiApiKey = savedAiKeys.firstOrNull().orEmpty(),
            aiApiKeys = savedAiKeys,
            aiDetectedProvider = runCatching {
                DetectedApiProvider.valueOf(prefs.getString("ai_detected_provider", DetectedApiProvider.UNKNOWN.name)!!)
            }.getOrDefault(DetectedApiProvider.UNKNOWN),
            aiSelectedModel = prefs.getString("ai_selected_model", "") ?: "",
            aiAvailableModels = availableModels,
            aiVerified = prefs.getBoolean("ai_verified", false),
            aiVerifyStatus = prefs.getString("ai_verify_status", "Not detected") ?: "Not detected",

            visionApiKeys = savedVisionKeys,
            visionVerified = prefs.getBoolean("vision_verified", false),
            visionVerifyStatus = prefs.getString("vision_verify_status", "Uses Engine 2 / Vision keys") ?: "Uses Engine 2 / Vision keys",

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
            defaultNotebookPage = prefs.getString("default_notebook_page", "") ?: "",
            googleClientId = (prefs.getString("google_client_id", "") ?: "")
                .trim()
                .ifBlank { BuildConfig.DEFAULT_GOOGLE_CLIENT_ID },
            googleAccountEmail = prefs.getString("google_account_email", "") ?: "",
            googleAccountName = prefs.getString("google_account_name", "") ?: "",
            googleRefreshToken = prefs.getString("google_refresh_token", "") ?: "",
            googleAccessToken = prefs.getString("google_access_token", "") ?: "",
            googleAccessTokenExpiryMs = prefs.getLong("google_token_expiry", 0L),
            lastCloudSyncEpochMs = prefs.getLong("last_cloud_sync", 0L),
            lastSyncStatus = prefs.getString("last_sync_status", "Not connected") ?: "Not connected",
            decisionPromptTemplate = prefs.getString("decision_prompt_template", null)
                ?.takeIf { it.isNotBlank() } ?: DecisionPromptConfig.DEFAULT_PROMPT_TEMPLATE,
            dailyRitualDefinition = prefs.getString("def_daily_ritual", null)
                ?.takeIf { it.isNotBlank() } ?: DecisionPromptConfig.DEFAULT_DAILY_RITUAL_DEF,
            milestoneRewardDefinition = prefs.getString("def_milestone_reward", null)
                ?.takeIf { it.isNotBlank() } ?: DecisionPromptConfig.DEFAULT_MILESTONE_REWARD_DEF,
            highValueIdeasDefinition = prefs.getString("def_high_value_ideas", null)
                ?.takeIf { it.isNotBlank() } ?: DecisionPromptConfig.DEFAULT_HIGH_VALUE_IDEAS_DEF,
            gratitudeDefinition = prefs.getString("def_gratitude", null)
                ?.takeIf { it.isNotBlank() } ?: DecisionPromptConfig.DEFAULT_GRATITUDE_DEF,
            othersDefinition = prefs.getString("def_others", null)
                ?.takeIf { it.isNotBlank() } ?: DecisionPromptConfig.DEFAULT_OTHERS_DEF,
        )
    }

    fun toSyncedSettings(s: AppSettings = _settings.value): SyncedUserSettings = SyncedUserSettings(
        updatedAtEpochMs = s.settingsUpdatedAtEpochMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        themePreference = s.themePreference.name,
        designPreset = s.designPreset.name,
        defaultNotebookPage = s.defaultNotebookPage,
        wakePhrase = s.wakePhrase,
        stopPhrase = s.stopPhrase,
        rewordingEnabled = s.rewordingEnabled,
        rewordingCustomPrompt = s.rewordingCustomPrompt,
        autoSaveHandsFreeEnabled = s.autoSaveHandsFreeEnabled,
        aiDetectedProvider = s.aiDetectedProvider.name,
        aiSelectedModel = s.aiSelectedModel,
        aiAvailableModels = s.aiAvailableModels,
        aiVerified = s.aiVerified,
        aiApiKeys = s.effectiveAiKeys(),
        transcriptionApiKeys = s.effectiveTranscriptionKeys(),
        visionApiKeys = s.visionApiKeys,
        decisionPromptTemplate = s.decisionPromptTemplate,
        dailyRitualDefinition = s.dailyRitualDefinition,
        milestoneRewardDefinition = s.milestoneRewardDefinition,
        highValueIdeasDefinition = s.highValueIdeasDefinition,
        gratitudeDefinition = s.gratitudeDefinition,
        othersDefinition = s.othersDefinition,
    )

    fun applyRemoteSyncedSettings(remote: SyncedUserSettings) {
        val current = _settings.value
        val mergedAiKeys = (remote.aiApiKeys + current.aiApiKeys)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val mergedVisionKeys = (remote.visionApiKeys + current.visionApiKeys)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val mergedSttKeys = (current.effectiveTranscriptionKeys() + remote.transcriptionApiKeys)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        if (remote.updatedAtEpochMs <= current.settingsUpdatedAtEpochMs) {
            if (mergedAiKeys != current.aiApiKeys || mergedVisionKeys != current.visionApiKeys || mergedSttKeys != current.transcriptionApiKeys) {
                saveState(
                    current.copy(
                        aiApiKey = mergedAiKeys.firstOrNull() ?: current.aiApiKey,
                        aiApiKeys = mergedAiKeys,
                        transcriptionApiKey = mergedSttKeys.firstOrNull() ?: current.transcriptionApiKey,
                        transcriptionApiKeys = mergedSttKeys,
                        visionApiKeys = mergedVisionKeys,
                    ),
                )
            }
            return
        }
        saveState(
            current.copy(
                settingsUpdatedAtEpochMs = remote.updatedAtEpochMs,
                themePreference = runCatching { ThemePreference.valueOf(remote.themePreference) }.getOrDefault(current.themePreference),
                designPreset = runCatching { DesignPreset.valueOf(remote.designPreset) }.getOrDefault(current.designPreset),
                defaultNotebookPage = remote.defaultNotebookPage.ifBlank { current.defaultNotebookPage },
                wakePhrase = remote.wakePhrase.ifBlank { current.wakePhrase },
                stopPhrase = remote.stopPhrase.ifBlank { current.stopPhrase },
                rewordingEnabled = remote.rewordingEnabled,
                rewordingCustomPrompt = remote.rewordingCustomPrompt,
                autoSaveHandsFreeEnabled = remote.autoSaveHandsFreeEnabled,
                aiDetectedProvider = runCatching { DetectedApiProvider.valueOf(remote.aiDetectedProvider) }.getOrDefault(current.aiDetectedProvider),
                aiSelectedModel = remote.aiSelectedModel.ifBlank { current.aiSelectedModel },
                aiAvailableModels = remote.aiAvailableModels.ifEmpty { current.aiAvailableModels },
                aiVerified = remote.aiVerified || current.aiVerified,
                aiApiKey = mergedAiKeys.firstOrNull() ?: current.aiApiKey,
                aiApiKeys = mergedAiKeys,
                transcriptionApiKey = mergedSttKeys.firstOrNull() ?: current.transcriptionApiKey,
                transcriptionApiKeys = mergedSttKeys,
                visionApiKeys = mergedVisionKeys,
                decisionPromptTemplate = remote.decisionPromptTemplate.ifBlank { current.decisionPromptTemplate },
                dailyRitualDefinition = remote.dailyRitualDefinition.ifBlank { current.dailyRitualDefinition },
                milestoneRewardDefinition = remote.milestoneRewardDefinition.ifBlank { current.milestoneRewardDefinition },
                highValueIdeasDefinition = remote.highValueIdeasDefinition.ifBlank { current.highValueIdeasDefinition },
                gratitudeDefinition = remote.gratitudeDefinition.ifBlank { current.gratitudeDefinition },
                othersDefinition = remote.othersDefinition.ifBlank { current.othersDefinition },
            ),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val prev = _settings.value
        val candidate = transform(prev)
        val syncFieldsChanged =
            candidate.themePreference != prev.themePreference ||
                candidate.designPreset != prev.designPreset ||
                candidate.defaultNotebookPage != prev.defaultNotebookPage ||
                candidate.wakePhrase != prev.wakePhrase ||
                candidate.stopPhrase != prev.stopPhrase ||
                candidate.rewordingEnabled != prev.rewordingEnabled ||
                candidate.rewordingCustomPrompt != prev.rewordingCustomPrompt ||
                candidate.autoSaveHandsFreeEnabled != prev.autoSaveHandsFreeEnabled ||
                candidate.aiDetectedProvider != prev.aiDetectedProvider ||
                candidate.aiSelectedModel != prev.aiSelectedModel ||
                candidate.aiAvailableModels != prev.aiAvailableModels ||
                candidate.aiVerified != prev.aiVerified ||
                candidate.aiApiKey != prev.aiApiKey ||
                candidate.aiApiKeys != prev.aiApiKeys ||
                candidate.transcriptionApiKey != prev.transcriptionApiKey ||
                candidate.transcriptionApiKeys != prev.transcriptionApiKeys ||
                candidate.visionApiKeys != prev.visionApiKeys ||
                candidate.decisionPromptTemplate != prev.decisionPromptTemplate ||
                candidate.dailyRitualDefinition != prev.dailyRitualDefinition ||
                candidate.milestoneRewardDefinition != prev.milestoneRewardDefinition ||
                candidate.highValueIdeasDefinition != prev.highValueIdeasDefinition ||
                candidate.gratitudeDefinition != prev.gratitudeDefinition ||
                candidate.othersDefinition != prev.othersDefinition
        val next = if (syncFieldsChanged) {
            candidate.copy(settingsUpdatedAtEpochMs = System.currentTimeMillis())
        } else {
            candidate
        }
        saveState(next)
    }

    private fun saveState(next: AppSettings) {
        _settings.value = next
        prefs.edit {
            putString("theme_preference", next.themePreference.name)
            putBoolean("onboarding_completed", next.onboardingCompleted)
            putString("wake_phrase", next.wakePhrase.trim().lowercase().ifBlank { "hey notepad, hey notebook" })
            putString("stop_phrase", next.stopPhrase.trim().lowercase().ifBlank { "stop notepad, stop notebook" })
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
            putBoolean("auto_wake_on_bluetooth_connect", next.autoWakeOnBluetoothConnect)
            putBoolean("auto_disconnect_on_bluetooth_off", next.autoDisconnectOnBluetoothOff)
            putBoolean("use_bluetooth_sco_wake_mic", next.useBluetoothScoForWakeMic)
            putString("wake_tone_preset", next.wakeTonePreset.name)
            putFloat("vad_sensitivity_level", next.vadSensitivityLevel.coerceIn(0.1f, 0.95f))
            putBoolean("cloud_earbud_routing_primary", next.cloudEarbudRoutingPrimary)
            putLong("settings_updated_at_ms", next.settingsUpdatedAtEpochMs)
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
            putBoolean("haptic_on_dictation_start_stop", next.hapticOnDictationStartStop)
            putString("haptic_intensity", next.hapticIntensity.name)
            putBoolean("auto_save_hands_free", next.autoSaveHandsFreeEnabled)
            putBoolean("auto_sync_on_capture", next.autoSyncOnCapture)
            putBoolean("periodic_sync_enabled", next.periodicSyncEnabled)
            putBoolean("lan_sync_enabled", next.lanSyncEnabled)
            putString("lan_peer_endpoint", next.lanPeerEndpoint.trim())

            val normSttKeys = next.effectiveTranscriptionKeys()
            putString("transcription_mode", next.transcriptionMode.name)
            putString("transcription_api_key", normSttKeys.firstOrNull().orEmpty())
            putString("transcription_api_keys", json.encodeToString(normSttKeys))
            putString("transcription_detected_provider", next.transcriptionDetectedProvider.name)
            putString("transcription_detected_model", next.transcriptionDetectedModel.trim())
            putBoolean("transcription_verified", next.transcriptionVerified)
            putString("transcription_verify_status", next.transcriptionVerifyStatus)
            putString("selected_local_stt_model_id", next.selectedLocalSttModelId)

            val normAiKeys = (listOf(next.aiApiKey) + next.aiApiKeys).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            putString("ai_engine_mode", next.aiEngineMode.name)
            putString("ai_api_key", normAiKeys.firstOrNull().orEmpty())
            putString("ai_api_keys", json.encodeToString(normAiKeys))
            putString("ai_detected_provider", next.aiDetectedProvider.name)
            putString("ai_selected_model", next.aiSelectedModel.trim())
            putString("ai_available_models", json.encodeToString(next.aiAvailableModels))
            putBoolean("ai_verified", next.aiVerified)
            putString("ai_verify_status", next.aiVerifyStatus)

            val normVisionKeys = next.visionApiKeys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            putString("vision_api_keys", json.encodeToString(normVisionKeys))
            putBoolean("vision_verified", next.visionVerified)
            putString("vision_verify_status", next.visionVerifyStatus)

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
            putString("decision_prompt_template", next.decisionPromptTemplate)
            putString("def_daily_ritual", next.dailyRitualDefinition)
            putString("def_milestone_reward", next.milestoneRewardDefinition)
            putString("def_high_value_ideas", next.highValueIdeasDefinition)
            putString("def_gratitude", next.gratitudeDefinition)
            putString("def_others", next.othersDefinition)
        }
    }
}
