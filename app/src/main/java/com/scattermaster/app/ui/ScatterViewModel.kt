package com.scattermaster.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.ai.ClassificationOutcome
import com.scattermaster.app.ai.DatePlacementResult
import com.scattermaster.app.analytics.TimeAnalyticsEngine
import com.scattermaster.app.analytics.TimeAnalyticsSummary
import com.scattermaster.app.capture.VoiceWakeStateBus
import com.scattermaster.app.capture.VoiceWakeUiState
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.data.model.RitualCheckStatus
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.export.NotebookBridgeExporter
import com.scattermaster.app.ingest.IngestedMediaResult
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

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _streamFilter = MutableStateFlow(StreamFilter.ALL)
    val streamFilter: StateFlow<StreamFilter> = _streamFilter.asStateFlow()

    private val _synthesisReport = MutableStateFlow<AiSynthesisReport?>(null)
    val synthesisReport: StateFlow<AiSynthesisReport?> = _synthesisReport.asStateFlow()

    private val _isSynthesizing = MutableStateFlow(false)
    val isSynthesizing: StateFlow<Boolean> = _isSynthesizing.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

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

    fun previewClassify(text: String): ClassificationOutcome =
        repository.previewClassification(text)

    suspend fun previewDateAndPlacement(text: String): DatePlacementResult =
        repository.previewDateAndPlacement(text)

    suspend fun extractImageOcr(uri: Uri): IngestedMediaResult =
        mediaHelper.extractFromImageUri(
            uri = uri,
            geminiApiKey = settings.value.geminiApiKey,
            geminiModel = settings.value.geminiModel,
        )

    suspend fun extractVideoNote(uri: Uri): IngestedMediaResult =
        mediaHelper.extractFromVideoUri(
            uri = uri,
            geminiApiKey = settings.value.geminiApiKey,
            geminiModel = settings.value.geminiModel,
        )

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
            val local = repository.buildSyncEnvelope()
            googleSync.syncEnvelope(local).fold(
                onSuccess = { merged ->
                    repository.applyMergedEnvelope(merged)
                    _statusBanner.value = "Synced ${merged.entries.size} thoughts with Google Drive"
                },
                onFailure = { err ->
                    _statusBanner.value = err.message ?: "Sync failed"
                },
            )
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
                _statusBanner.value = "Re-analyzed by ${updated.trace?.engine ?: "AI"}"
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
