package com.scattermaster.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.ai.ClassificationOutcome
import com.scattermaster.app.ai.CloudAiClient
import com.scattermaster.app.ai.CloudAudioTranscriber
import com.scattermaster.app.ai.DatePlacementResult
import com.scattermaster.app.ai.LocalLlmEngine
import com.scattermaster.app.ai.LocalLlmInstallState
import com.scattermaster.app.ai.LocalLlmModelSpec
import com.scattermaster.app.analytics.TimeAnalyticsEngine
import com.scattermaster.app.analytics.TimeAnalyticsSummary
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.capture.VoiceWakeService
import com.scattermaster.app.capture.VoiceWakeStateBus
import com.scattermaster.app.capture.VoiceWakeUiState
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.data.model.RitualCheckStatus
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.export.NotebookBridgeExporter
import com.scattermaster.app.ingest.IngestedMediaResult
import com.scattermaster.app.ingest.StructuredPhysicalNoteParser
import com.scattermaster.app.stt.DynamicModelCatalogFetcher
import com.scattermaster.app.stt.KwsInstallState
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelManager
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.LocalSpeechEngine
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.stt.SherpaKwsInstaller
import com.scattermaster.app.sync.AndroidLanSyncServer
import com.scattermaster.app.sync.AutoSyncScheduler
import com.scattermaster.app.sync.LanSyncClient
import com.scattermaster.app.sync.LanSyncDiscovery
import com.scattermaster.app.sync.ScatterSyncEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StreamFilter(val label: String, val bucket: BucketType? = null) {
    ALL("All"),
    DAILY_RITUAL("Rituals", BucketType.DAILY_RITUAL),
    MILESTONE_REWARD("Rewards", BucketType.MILESTONE_REWARD),
    HIGH_VALUE_IDEAS("Ideas", BucketType.HIGH_VALUE_IDEAS),
    GRATITUDE("Gratitude", BucketType.GRATITUDE),
    OTHERS("Others", BucketType.OTHERS),
}

class ScatterViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ScatterMasterApp
    private val repository = app.repository
    private val googleSync = app.googleSync
    private val mediaHelper = app.mediaIngestionHelper
    val settingsStore = app.settingsStore

    val localModelManager = LocalModelManager(app)
    val kwsInstaller = SherpaKwsInstaller(app)
    private val cloudTranscriber = CloudAudioTranscriber()
    private val cloudAiClient = CloudAiClient()

    val captures: StateFlow<List<CaptureWithTrace>> = repository.observeCaptures()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rituals: StateFlow<List<DailyRitual>> = repository.observeRituals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val todayCheckIns: StateFlow<List<RitualCheckIn>> = repository.observeCheckInsForToday()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCheckIns: StateFlow<List<RitualCheckIn>> = repository.observeAllCheckIns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rewards: StateFlow<List<MilestoneReward>> = repository.observeRewards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = settingsStore.settings
    val voiceWakeState: StateFlow<VoiceWakeUiState> = VoiceWakeStateBus.state

    val analytics: StateFlow<TimeAnalyticsSummary> = captures
        .combine(MutableStateFlow(Unit)) { list, _ ->
            TimeAnalyticsEngine.summarize(list.map { it.entry })
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            TimeAnalyticsEngine.summarize(emptyList()),
        )

    private val _localSttModels = MutableStateFlow(
        LocalModelCatalog.mergeWithDynamic(DynamicModelCatalogFetcher.loadCached(app)),
    )
    val localSttModels: StateFlow<List<LocalModelSpec>> = _localSttModels.asStateFlow()
    val localSttInstallStates: StateFlow<Map<String, ModelInstallState>> = localModelManager.states
    val localLlmInstallStates: StateFlow<Map<String, LocalLlmInstallState>> = LocalLlmEngine.installStates

    private val _isRefreshingSttCatalog = MutableStateFlow(false)
    val isRefreshingSttCatalog: StateFlow<Boolean> = _isRefreshingSttCatalog.asStateFlow()

    private val _sttCatalogStatus = MutableStateFlow("Built-in curated catalog (${LocalModelCatalog.CURATED_MODELS.size} verified models)")
    val sttCatalogStatus: StateFlow<String> = _sttCatalogStatus.asStateFlow()

    private val _isVerifyingSttKey = MutableStateFlow(false)
    val isVerifyingSttKey: StateFlow<Boolean> = _isVerifyingSttKey.asStateFlow()

    private val _isVerifyingAiKey = MutableStateFlow(false)
    val isVerifyingAiKey: StateFlow<Boolean> = _isVerifyingAiKey.asStateFlow()

    private val _isVerifyingLocalLlm = MutableStateFlow(false)
    val isVerifyingLocalLlm: StateFlow<Boolean> = _isVerifyingLocalLlm.asStateFlow()

    val kwsInstallState: StateFlow<KwsInstallState> = kwsInstaller.state

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _streamFilter = MutableStateFlow(StreamFilter.ALL)
    val streamFilter: StateFlow<StreamFilter> = _streamFilter.asStateFlow()

    val filteredCaptures: StateFlow<List<CaptureWithTrace>> = combine(
        captures,
        _searchQuery,
        _streamFilter,
    ) { all, query, filter ->
        val q = query.trim().lowercase()
        all.filter { item ->
            val targetBucket = filter.bucket
            val matchesBucket = if (targetBucket == null) {
                true
            } else {
                item.entry.bucket == targetBucket ||
                    item.trace?.assignedBuckets?.contains(targetBucket) == true
            }
            val matchesQuery = q.isEmpty() ||
                item.entry.rawText.lowercase().contains(q) ||
                item.entry.tags.any { it.lowercase().contains(q) } ||
                item.trace?.reasoningSummary?.lowercase()?.contains(q) == true
            matchesBucket && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bucketCounts: StateFlow<Map<StreamFilter, Int>> = captures
        .combine(MutableStateFlow(Unit)) { all, _ ->
            StreamFilter.entries.associateWith { filter ->
                val targetBucket = filter.bucket
                if (targetBucket == null) {
                    all.size
                } else {
                    all.count { item ->
                        item.entry.bucket == targetBucket ||
                            item.trace?.assignedBuckets?.contains(targetBucket) == true
                    }
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            StreamFilter.entries.associateWith { 0 },
        )

    private val _synthesisReport = MutableStateFlow<AiSynthesisReport?>(null)
    val synthesisReport: StateFlow<AiSynthesisReport?> = _synthesisReport.asStateFlow()

    private val _isSynthesizing = MutableStateFlow(false)
    val isSynthesizing: StateFlow<Boolean> = _isSynthesizing.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val lanDiscovery = LanSyncDiscovery(app)
    private var autoSyncJob: Job? = null
    private val androidLanServer = AndroidLanSyncServer(app) { incoming ->
        val local = repository.buildSyncEnvelope()
        val merged = ScatterSyncEngine.merge(
            local = local,
            remote = incoming,
            deviceName = "Android",
        )
        repository.applyMergedEnvelope(merged)
        settingsStore.update {
            it.copy(
                lastCloudSyncEpochMs = System.currentTimeMillis(),
                lastSyncStatus = "Instant LAN synced ${merged.entries.size} thoughts",
            )
        }
        merged
    }

    init {
        localModelManager.refreshInstalledStates(_localSttModels.value)
        LocalLlmEngine.refreshStates(app)
        androidLanServer.start()
        lanDiscovery.start()
        viewModelScope.launch {
            lanDiscovery.peers.collect { peers ->
                val discovered = peers.firstOrNull()?.endpointUrl.orEmpty()
                if (discovered.isNotBlank()) {
                    val cur = settings.value
                    if (cur.lanPeerEndpoint != discovered && cur.lanPeerEndpoint.isBlank()) {
                        settingsStore.update { it.copy(lanPeerEndpoint = discovered, lanSyncEnabled = true) }
                        triggerAutoSync(immediate = true)
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        autoSyncJob?.cancel()
        lanDiscovery.stop()
        androidLanServer.stop()
    }

    private fun triggerAutoSync(immediate: Boolean = false) {
        val s = settings.value
        val hasGoogle = s.googleRefreshToken.isNotBlank() || s.googleAccessToken.isNotBlank()
        val hasLan = s.lanSyncEnabled && s.lanPeerEndpoint.isNotBlank()
        if (!s.autoSyncOnCapture || (!hasGoogle && !hasLan)) return
        autoSyncJob?.cancel()
        autoSyncJob = viewModelScope.launch {
            if (!immediate) delay(350L)
            syncNowInternal(showNoTargetError = false)
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setStreamFilter(filter: StreamFilter) {
        _streamFilter.value = filter
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun setThemePreference(preference: ThemePreference) {
        settingsStore.update { it.copy(themePreference = preference) }
    }

    fun setDesignPreset(preset: DesignPreset) {
        settingsStore.update { it.copy(designPreset = preset) }
    }

    fun setFloatingBubbleSize(sizeDp: Float) {
        settingsStore.update { it.copy(floatingBubbleSizeDp = sizeDp.coerceIn(36f, 72f)) }
    }

    fun setFloatingBubbleStyle(style: FloatingBubbleStyle) {
        settingsStore.update { it.copy(floatingBubbleStyle = style) }
    }

    fun setShakePhoneToWakeBubble(enabled: Boolean) {
        settingsStore.update { it.copy(shakePhoneToWakeBubble = enabled) }
    }

    fun wakeSnoozedBubbleNow() {
        ScatterAccessibilityService.instance?.wakeFromSnoozeNow()
    }

    fun setRewordingEnabled(enabled: Boolean, customPrompt: String = settings.value.rewordingCustomPrompt) {
        settingsStore.update { it.copy(rewordingEnabled = enabled, rewordingCustomPrompt = customPrompt) }
    }

    fun setWakeListenMode(mode: WakeListenMode, timedMinutes: Int = settings.value.timedWakeDurationMinutes) {
        val clampedMins = timedMinutes.coerceIn(10, 180)
        settingsStore.update {
            it.copy(
                wakeListenMode = mode,
                timedWakeDurationMinutes = clampedMins,
                timedWakeEndsAtEpochMs = if (mode == WakeListenMode.TIMED_SESSION && VoiceWakeService.isRunning.value) {
                    System.currentTimeMillis() + clampedMins * 60_000L
                } else if (mode != WakeListenMode.TIMED_SESSION) {
                    0L
                } else {
                    it.timedWakeEndsAtEpochMs
                },
            )
        }
        if (VoiceWakeService.isRunning.value) {
            VoiceWakeService.reapplySettings(app)
        }
    }

    fun startTimedWakeSession(minutes: Int = settings.value.timedWakeDurationMinutes) {
        VoiceWakeService.startTimedSession(app, minutes.coerceIn(10, 180))
    }

    fun stopWakeService() {
        VoiceWakeService.stop(app)
    }

    fun installKwsWakeModel() {
        viewModelScope.launch {
            val ok = kwsInstaller.installIfNeeded()
            _statusBanner.value = if (ok) {
                "Installed lock-screen \"Hey Notepad\" / \"Hey Notebook\" KWS model (15 MB)"
            } else {
                "KWS wake model download failed"
            }
        }
    }

    fun uninstallKwsWakeModel() {
        kwsInstaller.uninstall()
    }

    fun setHapticPrefs(
        enabled: Boolean,
        intensity: com.scattermaster.app.data.model.HapticIntensity = settings.value.hapticIntensity,
    ) {
        settingsStore.update {
            it.copy(
                hapticOnDictationStartStop = enabled,
                hapticIntensity = intensity,
            )
        }
    }

    fun setAutoSaveHandsFreeEnabled(enabled: Boolean) {
        settingsStore.update { it.copy(autoSaveHandsFreeEnabled = enabled) }
    }

    fun addBackupTranscriptionKey(newKey: String) {
        val clean = newKey.trim()
        if (clean.isEmpty()) return
        settingsStore.update { s ->
            val merged = (s.effectiveTranscriptionKeys() + clean).distinct()
            s.copy(
                transcriptionApiKey = merged.firstOrNull().orEmpty(),
                transcriptionApiKeys = merged,
            )
        }
        verifyAndSaveTranscriptionKey(clean)
    }

    fun removeTranscriptionKey(keyToRemove: String) {
        settingsStore.update { s ->
            val remaining = s.effectiveTranscriptionKeys().filterNot { it == keyToRemove }
            val primary = remaining.firstOrNull().orEmpty()
            s.copy(
                transcriptionApiKey = primary,
                transcriptionApiKeys = remaining,
                transcriptionVerified = if (remaining.isEmpty()) false else s.transcriptionVerified,
                transcriptionVerifyStatus = if (remaining.isEmpty()) "Not detected" else s.transcriptionVerifyStatus,
            )
        }
    }

    fun promoteTranscriptionKey(key: String) {
        settingsStore.update { s ->
            val reordered = (listOf(key) + s.effectiveTranscriptionKeys().filterNot { it == key }).distinct()
            s.copy(transcriptionApiKey = key, transcriptionApiKeys = reordered)
        }
        verifyAndSaveTranscriptionKey(key)
    }

    fun addBackupAiKey(newKey: String) {
        val clean = newKey.trim()
        if (clean.isEmpty()) return
        settingsStore.update { s ->
            val merged = (s.effectiveAiKeys() + clean).distinct()
            s.copy(
                aiApiKey = merged.firstOrNull().orEmpty(),
                aiApiKeys = merged,
            )
        }
        verifyAndFetchAiModels(clean, settings.value.aiSelectedModel)
    }

    fun removeAiKey(keyToRemove: String) {
        settingsStore.update { s ->
            val remaining = (listOf(s.aiApiKey) + s.aiApiKeys).map { it.trim() }
                .filter { it.isNotEmpty() && it != keyToRemove }.distinct()
            s.copy(
                aiApiKey = remaining.firstOrNull().orEmpty(),
                aiApiKeys = remaining,
                aiVerified = if (remaining.isEmpty()) false else s.aiVerified,
                aiVerifyStatus = if (remaining.isEmpty()) "Not detected" else s.aiVerifyStatus,
            )
        }
    }

    fun promoteAiKey(key: String) {
        settingsStore.update { s ->
            val reordered = (listOf(key) + s.aiApiKeys.filterNot { it == key }).distinct()
            s.copy(aiApiKey = key, aiApiKeys = reordered)
        }
        verifyAndFetchAiModels(key, settings.value.aiSelectedModel)
    }

    fun addVisionKey(newKey: String) {
        val clean = newKey.trim()
        if (clean.isEmpty()) return
        settingsStore.update { s ->
            val merged = (s.visionApiKeys + clean).distinct()
            val provider = com.scattermaster.app.data.model.DetectedApiProvider.detectForAi(clean)
            s.copy(
                visionApiKeys = merged,
                visionVerified = true,
                visionVerifyStatus = "${merged.size} key(s) configured (${provider.displayName})",
                geminiApiKey = if (clean.startsWith("AIza") && s.geminiApiKey.isBlank()) clean else s.geminiApiKey,
            )
        }
    }

    fun removeVisionKey(keyToRemove: String) {
        settingsStore.update { s ->
            val remaining = s.visionApiKeys.filterNot { it == keyToRemove }
            s.copy(
                visionApiKeys = remaining,
                visionVerified = remaining.isNotEmpty(),
                visionVerifyStatus = if (remaining.isEmpty()) "Uses Engine 2 / Vision keys" else "${remaining.size} dedicated key(s)",
            )
        }
    }

    fun setAutoSyncPreferences(
        autoOnCapture: Boolean = settings.value.autoSyncOnCapture,
        periodic: Boolean = settings.value.periodicSyncEnabled,
        lanEnabled: Boolean = settings.value.lanSyncEnabled,
        lanEndpoint: String = settings.value.lanPeerEndpoint,
    ) {
        settingsStore.update {
            it.copy(
                autoSyncOnCapture = autoOnCapture,
                periodicSyncEnabled = periodic,
                lanSyncEnabled = lanEnabled,
                lanPeerEndpoint = lanEndpoint.trim(),
            )
        }
        AutoSyncScheduler.schedulePeriodic(app, periodic)
    }

    fun setTranscriptionMode(mode: TranscriptionMode) {
        settingsStore.update { it.copy(transcriptionMode = mode) }
    }

    fun verifyAndSaveTranscriptionKey(apiKey: String) {
        val clean = apiKey.trim()
        settingsStore.update {
            it.copy(
                transcriptionApiKey = clean,
                transcriptionVerified = false,
                transcriptionDetectedProvider = DetectedApiProvider.UNKNOWN,
                transcriptionDetectedModel = "",
                transcriptionVerifyStatus = if (clean.isEmpty()) "Not detected" else "Testing real audio clip...",
            )
        }
        if (clean.isEmpty() || _isVerifyingSttKey.value) return
        viewModelScope.launch {
            _isVerifyingSttKey.value = true
            val res = cloudTranscriber.verifyAndTestAudioKey(app, clean)
            settingsStore.update {
                it.copy(
                    transcriptionApiKey = clean,
                    transcriptionVerified = res.verified,
                    transcriptionDetectedProvider = res.detectedProvider,
                    transcriptionDetectedModel = if (res.verified) res.detectedModel else "",
                    transcriptionVerifyStatus = res.statusMessage,
                )
            }
            _statusBanner.value = res.statusMessage
            _isVerifyingSttKey.value = false
        }
    }

    fun refreshDynamicSttCatalog() {
        if (_isRefreshingSttCatalog.value) return
        viewModelScope.launch {
            _isRefreshingSttCatalog.value = true
            _sttCatalogStatus.value = "Fetching k2-fsa/sherpa-onnx live releases..."
            val res = DynamicModelCatalogFetcher.refresh(app)
            val merged = LocalModelCatalog.mergeWithDynamic(res.models)
            _localSttModels.value = merged
            localModelManager.refreshInstalledStates(merged)
            _sttCatalogStatus.value = if (res.errorMessage != null) {
                "Using cached/curated (${merged.size} models): ${res.errorMessage}"
            } else {
                "Loaded ${merged.size} models (${res.remoteAssetCount} live from k2-fsa/sherpa-onnx)"
            }
            _isRefreshingSttCatalog.value = false
        }
    }

    fun downloadLocalSttModel(spec: LocalModelSpec) {
        localModelManager.startDownload(spec) { success ->
            if (success && settings.value.selectedLocalSttModelId.isBlank()) {
                settingsStore.update { it.copy(selectedLocalSttModelId = spec.id) }
            }
        }
    }

    fun cancelLocalSttDownload(modelId: String) {
        localModelManager.cancelDownload(modelId)
    }

    fun selectLocalSttModel(modelId: String) {
        settingsStore.update {
            it.copy(
                transcriptionMode = TranscriptionMode.LOCAL_SHERPA,
                selectedLocalSttModelId = modelId,
            )
        }
    }

    fun uninstallLocalSttModel(spec: LocalModelSpec) {
        localModelManager.uninstall(spec)
        if (settings.value.selectedLocalSttModelId == spec.id) {
            val nextInstalled = _localSttModels.value.firstOrNull { localModelManager.isInstalled(it) }?.id.orEmpty()
            settingsStore.update { it.copy(selectedLocalSttModelId = nextInstalled) }
        }
    }

    fun setAiEngineMode(mode: AiEngineMode) {
        settingsStore.update { it.copy(aiEngineMode = mode) }
    }

    fun verifyAndFetchAiModels(apiKey: String, preferredModel: String = "") {
        val clean = apiKey.trim()
        settingsStore.update {
            it.copy(
                aiApiKey = clean,
                aiVerified = false,
                aiDetectedProvider = DetectedApiProvider.UNKNOWN,
                aiSelectedModel = "",
                aiAvailableModels = emptyList(),
                aiVerifyStatus = if (clean.isEmpty()) "Not detected" else "Detecting provider & fetching models...",
            )
        }
        if (clean.isEmpty() || _isVerifyingAiKey.value) return
        viewModelScope.launch {
            _isVerifyingAiKey.value = true
            val res = cloudAiClient.verifyAndFetchModels(clean, preferredModel)
            settingsStore.update {
                it.copy(
                    aiApiKey = clean,
                    aiVerified = res.verified,
                    aiDetectedProvider = res.detectedProvider,
                    aiSelectedModel = if (res.verified) res.selectedModel else "",
                    aiAvailableModels = if (res.verified) res.availableModels else emptyList(),
                    aiVerifyStatus = res.statusMessage,
                    geminiApiKey = if (res.detectedProvider == DetectedApiProvider.GEMINI && res.verified) clean else it.geminiApiKey,
                    geminiModel = if (res.detectedProvider == DetectedApiProvider.GEMINI && res.verified) res.selectedModel else it.geminiModel,
                )
            }
            _statusBanner.value = res.statusMessage
            _isVerifyingAiKey.value = false
        }
    }

    fun selectAiModel(modelId: String) {
        settingsStore.update {
            it.copy(
                aiSelectedModel = modelId,
                aiVerifyStatus = if (it.aiVerified) "Verified ${it.aiDetectedProvider.displayName} · $modelId" else it.aiVerifyStatus,
            )
        }
    }

    fun downloadLocalLlmModel(spec: LocalLlmModelSpec) {
        LocalLlmEngine.startDownload(app, spec)
    }

    fun cancelLocalLlmDownload(modelId: String) {
        LocalLlmEngine.cancelDownload(app, modelId)
    }

    fun uninstallLocalLlmModel(spec: LocalLlmModelSpec) {
        LocalLlmEngine.uninstall(app, spec)
    }

    fun selectLocalLlmModel(preference: LocalLlmRuntimePreference, modelId: String = settings.value.selectedLocalLlmModelId) {
        settingsStore.update {
            it.copy(
                aiEngineMode = AiEngineMode.LOCAL_LLM,
                localLlmPreference = preference,
                selectedLocalLlmModelId = modelId,
                localLlmVerified = false,
                localLlmVerifyStatus = "Not tested",
            )
        }
    }

    fun verifyLocalLlm() {
        if (_isVerifyingLocalLlm.value) return
        viewModelScope.launch {
            _isVerifyingLocalLlm.value = true
            val cur = settings.value
            settingsStore.update { it.copy(localLlmVerifyStatus = "Testing local LLM inference...") }
            val res = LocalLlmEngine.verifyLocalRuntime(app, cur.localLlmPreference, cur.selectedLocalLlmModelId)
            settingsStore.update {
                it.copy(
                    localLlmVerified = res.verified,
                    localLlmVerifyStatus = res.statusMessage,
                )
            }
            _statusBanner.value = res.statusMessage
            _isVerifyingLocalLlm.value = false
        }
    }

    fun reclassifyPendingWithAi() {
        viewModelScope.launch {
            val count = repository.reclassifyPendingEntries()
            _statusBanner.value = if (count > 0) {
                "AI classified $count pending note(s) with cross-referencing"
            } else {
                "No pending notes needed AI re-classification"
            }
        }
    }

    fun previewClassify(text: String): ClassificationOutcome =
        repository.previewClassification(text)

    suspend fun previewDateAndPlacement(text: String): DatePlacementResult =
        repository.previewDateAndPlacement(text)

    suspend fun extractImageOcr(uri: Uri): IngestedMediaResult {
        val s = settings.value
        val visionKeys = s.effectiveVisionKeys()
        return mediaHelper.extractFromImageUri(
            uri = uri,
            geminiApiKey = visionKeys.firstOrNull { it.startsWith("AIza") }.orEmpty(),
            geminiModel = s.geminiModel,
            groqApiKey = visionKeys.firstOrNull { it.startsWith("gsk_") }.orEmpty(),
            allKeys = visionKeys,
        )
    }

    suspend fun extractVideoNote(uri: Uri): IngestedMediaResult {
        val s = settings.value
        val visionKeys = s.effectiveVisionKeys()
        return mediaHelper.extractFromVideoUri(
            uri = uri,
            geminiApiKey = visionKeys.firstOrNull { it.startsWith("AIza") }.orEmpty(),
            geminiModel = s.geminiModel,
            groqApiKey = visionKeys.firstOrNull { it.startsWith("gsk_") }.orEmpty(),
            allKeys = visionKeys,
            transcriptionKeys = s.effectiveTranscriptionKeys(),
        )
    }

    fun captureIngestedItems(
        text: String,
        source: CaptureSource,
        mediaSummary: String?,
        bucketOverride: BucketType?,
        splitMultiple: Boolean,
        notebookPageRef: String?,
    ) {
        viewModelScope.launch {
            val structured = StructuredPhysicalNoteParser.parseIfStructured(text)
            if (structured != null) {
                structured.forEach { item ->
                    repository.captureThought(
                        rawText = item.text,
                        source = CaptureSource.PHYSICAL_NOTE,
                        bucketOverride = bucketOverride,
                        capturedAtEpochMs = item.epochMs,
                        resolveDatesAndPlacement = false,
                        mediaSummary = mediaSummary ?: "Physical note",
                        explicitLocalDate = item.localDate,
                        explicitDayOfWeek = item.dayOfWeek,
                        unclassifiedTime = true,
                        extraTags = listOf("Physical note"),
                    )
                }
                val dateCount = structured.map { it.localDate }.distinct().size
                _statusBanner.value = "Captured ${structured.size} Physical notes across $dateCount date(s)"
                triggerAutoSync()
                return@launch
            }

            val items = if (splitMultiple) {
                com.scattermaster.app.ingest.MediaIngestionHelper.splitNotebookItems(text)
            } else {
                listOf(text.trim()).filter { it.isNotEmpty() }
            }
            val cleanPageRef = notebookPageRef?.trim()?.takeIf { it.isNotEmpty() }
            items.forEach { itemText ->
                repository.captureThought(
                    rawText = itemText,
                    source = source,
                    bucketOverride = bucketOverride,
                    resolveDatesAndPlacement = true,
                    mediaSummary = mediaSummary,
                    syncedToNotebook = cleanPageRef != null,
                    notebookPageRef = cleanPageRef,
                )
            }
            _statusBanner.value = if (items.size > 1) {
                "Imported ${items.size} notes into Notebook"
            } else {
                "Imported note into Notebook"
            }
            triggerAutoSync()
        }
    }

    fun retryPendingReword(entryId: String) {
        viewModelScope.launch {
            val ok = repository.retryPendingReword(entryId)
            _statusBanner.value = if (ok) "Rewording & classification updated" else "Still offline or AI key unavailable"
            if (ok) triggerAutoSync()
        }
    }

    fun captureThought(
        text: String,
        source: CaptureSource,
        audioDeviceName: String?,
        bucketOverride: BucketType?,
        resolveDatesAndPlacement: Boolean = false,
        mediaSummary: String? = null,
        audioFilePath: String? = null,
        transcriptionEngine: String? = null,
        rewordPending: Boolean = false,
        rawUnrewordedText: String? = null,
    ) {
        viewModelScope.launch {
            val structured = StructuredPhysicalNoteParser.parseIfStructured(text)
            if (structured != null) {
                structured.forEach { item ->
                    repository.captureThought(
                        rawText = item.text,
                        source = CaptureSource.PHYSICAL_NOTE,
                        bucketOverride = bucketOverride,
                        capturedAtEpochMs = item.epochMs,
                        resolveDatesAndPlacement = false,
                        mediaSummary = mediaSummary ?: "Physical note",
                        explicitLocalDate = item.localDate,
                        explicitDayOfWeek = item.dayOfWeek,
                        unclassifiedTime = true,
                        extraTags = listOf("Physical note"),
                    )
                }
                val dateCount = structured.map { it.localDate }.distinct().size
                _statusBanner.value = "Captured ${structured.size} Physical notes across $dateCount date(s)"
                triggerAutoSync()
                return@launch
            }

            val saved = repository.captureThought(
                rawText = text,
                source = source,
                audioDeviceName = audioDeviceName,
                bucketOverride = bucketOverride,
                resolveDatesAndPlacement = resolveDatesAndPlacement,
                mediaSummary = mediaSummary,
                audioFilePath = audioFilePath,
                transcriptionEngine = transcriptionEngine,
                rewordPending = rewordPending,
                rawUnrewordedText = rawUnrewordedText,
            )
            _statusBanner.value = if (resolveDatesAndPlacement) {
                "Imported to ${saved.entry.localDate} (${saved.entry.bucket.displayName})"
            } else {
                "Captured to ${saved.entry.bucket.displayName}"
            }
            triggerAutoSync()
        }
    }

    fun setStatusBanner(message: String) {
        _statusBanner.value = message
    }

    fun completeNativeGoogleAuth(accessToken: String) {
        viewModelScope.launch {
            _isSyncing.value = true
            googleSync.completeNativeAuth(accessToken).fold(
                onSuccess = { email ->
                    _statusBanner.value = "Connected Google Account ($email)"
                    val local = repository.buildSyncEnvelope()
                    googleSync.syncEnvelope(local).fold(
                        onSuccess = { merged ->
                            repository.applyMergedEnvelope(merged)
                            _statusBanner.value = "Synced ${merged.entries.size} thoughts with Google Drive"
                        },
                        onFailure = { err ->
                            _statusBanner.value = err.message ?: "Connected, but initial sync failed"
                        },
                    )
                },
                onFailure = { err ->
                    _statusBanner.value = err.message ?: "Google sign-in failed"
                },
            )
            _isSyncing.value = false
        }
    }

    fun startGoogleOAuth(clientId: String) {
        settingsStore.update { it.copy(googleClientId = clientId) }
        googleSync.launchOAuthSignIn(clientId).onFailure { err ->
            _statusBanner.value = err.message ?: "Could not launch Google sign-in"
        }
    }

    fun handleOAuthRedirect(uri: Uri) {
        viewModelScope.launch {
            _isSyncing.value = true
            googleSync.handleAuthRedirect(uri).fold(
                onSuccess = { email ->
                    _statusBanner.value = "Connected Google Account ($email)"
                    val local = repository.buildSyncEnvelope()
                    googleSync.syncEnvelope(local).onSuccess { merged ->
                        repository.applyMergedEnvelope(merged)
                        _statusBanner.value = "Synced ${merged.entries.size} thoughts"
                    }
                },
                onFailure = { err ->
                    _statusBanner.value = err.message ?: "Google sign-in failed"
                },
            )
            _isSyncing.value = false
        }
    }

    fun syncNow() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            syncNowInternal(showNoTargetError = true)
        }
    }

    private suspend fun syncNowInternal(showNoTargetError: Boolean) {
        if (_isSyncing.value) return
        _isSyncing.value = true
        try {
            val s = settings.value
            val hasGoogle = s.googleRefreshToken.isNotBlank() || s.googleAccessToken.isNotBlank()
            val discoveredPeer = lanDiscovery.peers.value.firstOrNull()?.endpointUrl.orEmpty()
            val targetEndpoint = s.lanPeerEndpoint.ifBlank { discoveredPeer }
            val hasLan = s.lanSyncEnabled && targetEndpoint.isNotBlank()

            if (!hasGoogle && !hasLan) {
                if (showNoTargetError) {
                    _statusBanner.value = "Connect Google Account or enable Wi-Fi LAN Peer Sync first"
                }
                return
            }

            if (hasGoogle) {
                val local = repository.buildSyncEnvelope()
                googleSync.syncEnvelope(local).fold(
                    onSuccess = { merged ->
                        repository.applyMergedEnvelope(merged)
                        _statusBanner.value = "Synced ${merged.entries.size} thoughts with Google Drive"
                    },
                    onFailure = { err ->
                        if (showNoTargetError) {
                            _statusBanner.value = err.message ?: "Google Drive sync failed"
                        }
                    },
                )
            }
            if (hasLan) {
                val local = repository.buildSyncEnvelope()
                LanSyncClient.syncWithPeer(targetEndpoint, local).fold(
                    onSuccess = { merged ->
                        repository.applyMergedEnvelope(merged)
                        settingsStore.update {
                            it.copy(
                                lanPeerEndpoint = targetEndpoint,
                                lastCloudSyncEpochMs = System.currentTimeMillis(),
                                lastSyncStatus = "LAN Synced ${merged.entries.size} thoughts",
                            )
                        }
                        if (showNoTargetError) {
                            _statusBanner.value = "Synced ${merged.entries.size} thoughts via Wi-Fi LAN"
                        }
                    },
                    onFailure = { err ->
                        if (showNoTargetError) {
                            _statusBanner.value = err.message ?: "LAN sync failed"
                        }
                    },
                )
            }
        } finally {
            _isSyncing.value = false
        }
    }

    fun signOutGoogle() {
        googleSync.signOut()
        _statusBanner.value = "Signed out of Google sync"
    }

    fun overrideBucket(entryId: String, newBucket: BucketType) {
        viewModelScope.launch {
            repository.overrideBucket(entryId, newBucket)
            _statusBanner.value = "Moved to ${newBucket.displayName}"
            triggerAutoSync()
        }
    }

    fun toggleAssignedBucket(entryId: String, bucket: BucketType) {
        viewModelScope.launch {
            repository.toggleAssignedBucket(entryId, bucket)
            triggerAutoSync()
        }
    }

    fun resetDecisionPromptToDefaults() {
        settingsStore.update { s ->
            s.copy(
                decisionPromptTemplate = com.scattermaster.app.ai.DecisionPromptConfig.DEFAULT_PROMPT_TEMPLATE,
                dailyRitualDefinition = com.scattermaster.app.ai.DecisionPromptConfig.DEFAULT_DAILY_RITUAL_DEF,
                milestoneRewardDefinition = com.scattermaster.app.ai.DecisionPromptConfig.DEFAULT_MILESTONE_REWARD_DEF,
                highValueIdeasDefinition = com.scattermaster.app.ai.DecisionPromptConfig.DEFAULT_HIGH_VALUE_IDEAS_DEF,
                gratitudeDefinition = com.scattermaster.app.ai.DecisionPromptConfig.DEFAULT_GRATITUDE_DEF,
                othersDefinition = com.scattermaster.app.ai.DecisionPromptConfig.DEFAULT_OTHERS_DEF,
            )
        }
        _statusBanner.value = "Decision prompt & category definitions reset to defaults"
    }

    fun importNativeJson(rawJson: String) {
        viewModelScope.launch {
            runCatching {
                val incoming = com.scattermaster.app.export.NotebookBridgeExporter.decodeImportEnvelope(rawJson)
                val local = repository.buildSyncEnvelope()
                val merged = com.scattermaster.app.sync.ScatterSyncEngine.merge(
                    local = local,
                    remote = incoming,
                    deviceName = "Android",
                )
                repository.applyMergedEnvelope(merged)
                incoming.entries.size
            }.onSuccess { importedCount ->
                _statusBanner.value = "Imported $importedCount thoughts from native JSON"
                if (settings.value.autoSyncOnCapture) syncNow()
            }.onFailure { err ->
                _statusBanner.value = "JSON import failed: ${err.message ?: "invalid schema"}"
            }
        }
    }

    fun reclassifyEntry(entryId: String) {
        viewModelScope.launch {
            val updated = repository.reclassifyWithCurrentAi(entryId)
            if (updated != null) {
                _statusBanner.value = "Analyzed by ${updated.trace?.engine ?: "AI"}"
                triggerAutoSync()
            }
        }
    }

    fun toggleNotebookSync(entry: CaptureEntry, pageRef: String? = null) {
        viewModelScope.launch {
            val nextSynced = !entry.syncedToNotebook
            val resolvedPage = if (nextSynced) {
                pageRef?.takeIf { it.isNotBlank() } ?: settings.value.defaultNotebookPage
            } else {
                entry.notebookPageRef
            }
            repository.updateNotebookSync(entry.id, nextSynced, resolvedPage)
            triggerAutoSync()
        }
    }

    fun deleteCapture(entryId: String) {
        viewModelScope.launch {
            repository.deleteCapture(entryId)
            triggerAutoSync()
        }
    }

    fun promoteToRitual(entry: CaptureEntry, cueWindow: String = entry.timeBlock.label) {
        viewModelScope.launch {
            repository.promoteCaptureToRitual(entry, cueWindow)
            _statusBanner.value = "Added to active Daily Rituals"
            triggerAutoSync()
        }
    }

    fun createRitual(title: String, cueWindow: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createRitual(title, cueWindow)
            _statusBanner.value = "Created Daily Ritual"
            triggerAutoSync()
        }
    }

    fun toggleRitualActive(ritual: DailyRitual) {
        viewModelScope.launch {
            repository.toggleRitualActive(ritual)
            triggerAutoSync()
        }
    }

    fun deleteRitual(ritualId: String) {
        viewModelScope.launch {
            repository.deleteRitual(ritualId)
            triggerAutoSync()
        }
    }

    fun recordCheckIn(ritual: DailyRitual, status: RitualCheckStatus, note: String) {
        viewModelScope.launch {
            repository.recordRitualCheckIn(ritual, status, note)
            triggerAutoSync()
        }
    }

    fun promoteToReward(
        entry: CaptureEntry,
        milestoneTitle: String,
        targetSteps: Int,
        linkedRitualId: String?,
    ) {
        viewModelScope.launch {
            repository.promoteCaptureToReward(entry, milestoneTitle, targetSteps, linkedRitualId)
            _statusBanner.value = "Added to Milestone Rewards"
            triggerAutoSync()
        }
    }

    fun createReward(
        title: String,
        milestoneTitle: String,
        targetSteps: Int,
        linkedRitualId: String?,
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createReward(title, milestoneTitle, targetSteps, linkedRitualId)
            _statusBanner.value = "Created Milestone Reward"
            triggerAutoSync()
        }
    }

    fun incrementMilestoneStep(reward: MilestoneReward) {
        viewModelScope.launch {
            repository.incrementMilestoneStep(reward)
            triggerAutoSync()
        }
    }

    fun claimReward(reward: MilestoneReward) {
        viewModelScope.launch {
            repository.claimReward(reward)
            _statusBanner.value = "Milestone Reward claimed"
            triggerAutoSync()
        }
    }

    fun deleteReward(rewardId: String) {
        viewModelScope.launch {
            repository.deleteReward(rewardId)
            triggerAutoSync()
        }
    }

    fun runAiSynthesis() {
        if (_isSynthesizing.value) return
        viewModelScope.launch {
            _isSynthesizing.value = true
            runCatching { repository.generateAiSynthesis() }
                .onSuccess { _synthesisReport.value = it }
            _isSynthesizing.value = false
        }
    }

    fun buildExportText(format: NotebookExportFormat, includeTraces: Boolean = true): String =
        NotebookBridgeExporter.export(
            format = format,
            items = captures.value,
            rituals = rituals.value,
            checkIns = allCheckIns.value,
            rewards = rewards.value,
            includeTracesInMarkdown = includeTraces,
        )
}
