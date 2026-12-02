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
import com.scattermaster.app.stt.DynamicModelCatalogFetcher
import com.scattermaster.app.stt.KwsInstallState
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelManager
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.LocalSpeechEngine
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.stt.SherpaKwsInstaller
import com.scattermaster.app.sync.AutoSyncScheduler
import com.scattermaster.app.sync.LanSyncClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StreamFilter(val label: String) {
    ALL("All"),
    DAILY_RITUAL("Daily Rituals"),
    MILESTONE_REWARD("Milestone Rewards"),
    PENDING_NOTEBOOK("Unsynced"),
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

    private val _isVerifyingPicovoice = MutableStateFlow(false)
    val isVerifyingPicovoice: StateFlow<Boolean> = _isVerifyingPicovoice.asStateFlow()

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
            val matchesBucket = when (filter) {
                StreamFilter.ALL -> true
                StreamFilter.DAILY_RITUAL -> item.entry.bucket == BucketType.DAILY_RITUAL
                StreamFilter.MILESTONE_REWARD -> item.entry.bucket == BucketType.MILESTONE_REWARD
                StreamFilter.PENDING_NOTEBOOK -> !item.entry.syncedToNotebook
            }
            val matchesQuery = q.isEmpty() ||
                item.entry.rawText.lowercase().contains(q) ||
                item.entry.tags.any { it.lowercase().contains(q) } ||
                item.trace?.reasoningSummary?.lowercase()?.contains(q) == true
            matchesBucket && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _synthesisReport = MutableStateFlow<AiSynthesisReport?>(null)
    val synthesisReport: StateFlow<AiSynthesisReport?> = _synthesisReport.asStateFlow()

    private val _isSynthesizing = MutableStateFlow(false)
    val isSynthesizing: StateFlow<Boolean> = _isSynthesizing.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        localModelManager.refreshInstalledStates(_localSttModels.value)
        LocalLlmEngine.refreshStates(app)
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
        settingsStore.update {
            it.copy(
                wakeListenMode = mode,
                timedWakeDurationMinutes = timedMinutes.coerceIn(10, 180),
            )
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

    fun verifyPicovoiceAccessKey(accessKey: String) {
        val clean = accessKey.trim()
        settingsStore.update {
            it.copy(
                picovoiceAccessKey = clean,
                picovoiceVerified = false,
                picovoiceVerifyStatus = if (clean.isEmpty()) "Not tested" else "Checking Picovoice license...",
            )
        }
        if (clean.isEmpty() || _isVerifyingPicovoice.value) return
        viewModelScope.launch {
            _isVerifyingPicovoice.value = true
            val cheetahSpec = _localSttModels.value.firstOrNull {
                it.id.startsWith("cheetah-") && localModelManager.isInstalled(it)
            }
            val modelDir = cheetahSpec?.let { localModelManager.modelDir(it.id) }
            val res = LocalSpeechEngine.verifyPicovoiceKey(app, clean, modelDir)
            settingsStore.update {
                it.copy(
                    picovoiceAccessKey = clean,
                    picovoiceVerified = res.isSuccess,
                    picovoiceVerifyStatus = res.getOrElse { err -> "Failed: ${err.message}" },
                )
            }
            _statusBanner.value = res.getOrElse { err -> "Picovoice error: ${err.message}" }
            _isVerifyingPicovoice.value = false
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
        val geminiKey = if (s.aiDetectedProvider == DetectedApiProvider.GEMINI) s.aiApiKey else s.geminiApiKey
        val groqKey = when {
            s.aiDetectedProvider == DetectedApiProvider.GROQ -> s.aiApiKey
            s.transcriptionDetectedProvider == DetectedApiProvider.GROQ -> s.transcriptionApiKey
            else -> ""
        }
        return mediaHelper.extractFromImageUri(
            uri = uri,
            geminiApiKey = geminiKey,
            geminiModel = s.geminiModel,
            groqApiKey = groqKey,
        )
    }

    suspend fun extractVideoNote(uri: Uri): IngestedMediaResult {
        val s = settings.value
        val geminiKey = if (s.aiDetectedProvider == DetectedApiProvider.GEMINI) s.aiApiKey else s.geminiApiKey
        val groqKey = when {
            s.aiDetectedProvider == DetectedApiProvider.GROQ -> s.aiApiKey
            s.transcriptionDetectedProvider == DetectedApiProvider.GROQ -> s.transcriptionApiKey
            else -> ""
        }
        return mediaHelper.extractFromVideoUri(
            uri = uri,
            geminiApiKey = geminiKey,
            geminiModel = s.geminiModel,
            groqApiKey = groqKey,
        )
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
    ) {
        viewModelScope.launch {
            val saved = repository.captureThought(
                rawText = text,
                source = source,
                audioDeviceName = audioDeviceName,
                bucketOverride = bucketOverride,
                resolveDatesAndPlacement = resolveDatesAndPlacement,
                mediaSummary = mediaSummary,
                audioFilePath = audioFilePath,
                transcriptionEngine = transcriptionEngine,
            )
            _statusBanner.value = if (resolveDatesAndPlacement) {
                "Imported to ${saved.entry.localDate} (${saved.entry.bucket.displayName})"
            } else {
                "Captured to ${saved.entry.bucket.displayName}"
            }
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
            _isSyncing.value = true
            val s = settings.value
            val hasGoogle = s.googleRefreshToken.isNotBlank() || s.googleAccessToken.isNotBlank()
            val hasLan = s.lanSyncEnabled && s.lanPeerEndpoint.isNotBlank()

            if (!hasGoogle && !hasLan) {
                _statusBanner.value = "Connect Google Account or enable Wi-Fi LAN Peer Sync first"
                _isSyncing.value = false
                return@launch
            }

            if (hasGoogle) {
                val local = repository.buildSyncEnvelope()
                googleSync.syncEnvelope(local).fold(
                    onSuccess = { merged ->
                        repository.applyMergedEnvelope(merged)
                        _statusBanner.value = "Synced ${merged.entries.size} thoughts with Google Drive"
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.message ?: "Google Drive sync failed"
                    },
                )
            }
            if (hasLan) {
                val local = repository.buildSyncEnvelope()
                LanSyncClient.syncWithPeer(s.lanPeerEndpoint, local).fold(
                    onSuccess = { merged ->
                        repository.applyMergedEnvelope(merged)
                        settingsStore.update {
                            it.copy(
                                lastCloudSyncEpochMs = System.currentTimeMillis(),
                                lastSyncStatus = "LAN Synced ${merged.entries.size} thoughts",
                            )
                        }
                        _statusBanner.value = "Synced ${merged.entries.size} thoughts via Wi-Fi LAN"
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.message ?: "LAN sync failed"
                    },
                )
            }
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
        }
    }

    fun reclassifyEntry(entryId: String) {
        viewModelScope.launch {
            val updated = repository.reclassifyWithCurrentAi(entryId)
            if (updated != null) {
                _statusBanner.value = "Analyzed by ${updated.trace?.engine ?: "AI"}"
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
        }
    }

    fun deleteCapture(entryId: String) {
        viewModelScope.launch {
            repository.deleteCapture(entryId)
        }
    }

    fun promoteToRitual(entry: CaptureEntry, cueWindow: String = entry.timeBlock.label) {
        viewModelScope.launch {
            repository.promoteCaptureToRitual(entry, cueWindow)
            _statusBanner.value = "Added to active Daily Rituals"
        }
    }

    fun createRitual(title: String, cueWindow: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createRitual(title, cueWindow)
            _statusBanner.value = "Created Daily Ritual"
        }
    }

    fun toggleRitualActive(ritual: DailyRitual) {
        viewModelScope.launch {
            repository.toggleRitualActive(ritual)
        }
    }

    fun deleteRitual(ritualId: String) {
        viewModelScope.launch {
            repository.deleteRitual(ritualId)
        }
    }

    fun recordCheckIn(ritual: DailyRitual, status: RitualCheckStatus, note: String) {
        viewModelScope.launch {
            repository.recordRitualCheckIn(ritual, status, note)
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
        }
    }

    fun incrementMilestoneStep(reward: MilestoneReward) {
        viewModelScope.launch {
            repository.incrementMilestoneStep(reward)
        }
    }

    fun claimReward(reward: MilestoneReward) {
        viewModelScope.launch {
            repository.claimReward(reward)
            _statusBanner.value = "Milestone Reward claimed"
        }
    }

    fun deleteReward(rewardId: String) {
        viewModelScope.launch {
            repository.deleteReward(rewardId)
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
