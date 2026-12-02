package com.scattermaster.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Redeem
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.scattermaster.app.capture.PermissionNavigator
import com.scattermaster.app.capture.VoiceWakeMode
import com.scattermaster.app.capture.VoiceWakeService
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.ui.ScatterViewModel
import com.scattermaster.app.ui.components.QuickCaptureSheet
import com.scattermaster.app.ui.components.TraceInspectorSheet
import com.scattermaster.app.ui.screens.CaptureSetupSheet
import com.scattermaster.app.ui.screens.IngestSheet
import com.scattermaster.app.ui.screens.OnboardingWizardDialog
import com.scattermaster.app.ui.screens.RewardsScreen
import com.scattermaster.app.ui.screens.RhythmBridgeScreen
import com.scattermaster.app.ui.screens.RitualsScreen
import com.scattermaster.app.ui.screens.StreamScreen
import com.scattermaster.app.ui.theme.ScatterMasterTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class ScatterTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    STREAM("Stream", Icons.Rounded.EditNote, Icons.Outlined.EditNote),
    RITUALS("Rituals", Icons.Rounded.CheckCircle, Icons.Outlined.CheckCircle),
    REWARDS("Rewards", Icons.Rounded.Redeem, Icons.Outlined.Redeem),
    RHYTHM("Rhythm", Icons.Rounded.AutoGraph, Icons.Outlined.AutoGraph),
}

class MainActivity : ComponentActivity() {
    private val vm: ScatterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentForOAuth(intent)
        setContent {
            val settings by vm.settings.collectAsState()
            val darkTheme = when (settings.themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            ScatterMasterTheme(
                darkTheme = darkTheme,
                themePreference = settings.themePreference,
                designPreset = settings.designPreset,
            ) {
                ScatterMasterRoot(vm = vm, isDarkTheme = darkTheme)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentForOAuth(intent)
    }

    private fun handleIntentForOAuth(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "com.scattermaster.app" && data.host == "oauth2redirect") {
            vm.handleOAuthRedirect(data)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScatterMasterRoot(
    vm: ScatterViewModel,
    isDarkTheme: Boolean,
) {
    val context = LocalContext.current

    val allCaptures by vm.captures.collectAsState()
    val filteredCaptures by vm.filteredCaptures.collectAsState()
    val rituals by vm.rituals.collectAsState()
    val todayCheckIns by vm.todayCheckIns.collectAsState()
    val rewards by vm.rewards.collectAsState()
    val settings by vm.settings.collectAsState()
    val voiceWakeState by vm.voiceWakeState.collectAsState()
    val analytics by vm.analytics.collectAsState()
    val searchQuery by vm.searchQuery.collectAsState()
    val activeFilter by vm.streamFilter.collectAsState()
    val synthesisReport by vm.synthesisReport.collectAsState()
    val isSynthesizing by vm.isSynthesizing.collectAsState()
    val isSyncing by vm.isSyncing.collectAsState()
    val statusBanner by vm.statusBanner.collectAsState()

    val localSttModels by vm.localSttModels.collectAsState()
    val localSttInstallStates by vm.localSttInstallStates.collectAsState()
    val isRefreshingSttCatalog by vm.isRefreshingSttCatalog.collectAsState()
    val sttCatalogStatus by vm.sttCatalogStatus.collectAsState()
    val isVerifyingSttKey by vm.isVerifyingSttKey.collectAsState()
    val isVerifyingAiKey by vm.isVerifyingAiKey.collectAsState()
    val isVerifyingPicovoice by vm.isVerifyingPicovoice.collectAsState()
    val localLlmInstallStates by vm.localLlmInstallStates.collectAsState()
    val isVerifyingLocalLlm by vm.isVerifyingLocalLlm.collectAsState()
    val kwsInstallState by vm.kwsInstallState.collectAsState()

    var activeTab by remember { mutableStateOf(ScatterTab.STREAM) }
    var quickCaptureSource by remember { mutableStateOf<CaptureSource?>(null) }
    var startVoiceInSheet by remember { mutableStateOf(false) }
    var inspectedTraceItem by remember { mutableStateOf<CaptureWithTrace?>(null) }
    var showCaptureSetup by remember { mutableStateOf(false) }
    var showIngestSheet by remember { mutableStateOf(false) }
    var forceShowOnboarding by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearStatusBanner()
    }

    var permissionTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permissionTick++
        vm.kwsInstaller.refreshState()
    }

    val hasMicPermission = remember(permissionTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val hasNotificationPermission = remember(permissionTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    val hasBluetoothPermission = remember(permissionTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    val hasOverlayPermission = remember(permissionTick, showCaptureSetup) {
        Settings.canDrawOverlays(context)
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionTick++
    }

    fun requestCapturePermissions() {
        val needed = buildList {
            if (!hasMicPermission) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothPermission) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }.toTypedArray()

        val activity = context as? Activity
        if (activity != null && needed.isNotEmpty()) {
            PermissionNavigator.requestRuntimeOrOpenSettings(activity, needed) { perms ->
                permissionsLauncher.launch(perms)
            }
        } else if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed)
        } else if (activity != null) {
            PermissionNavigator.openAppDetails(activity)
        }
    }

    fun toggleVoiceWake(enable: Boolean) {
        if (enable && !hasMicPermission) {
            requestCapturePermissions()
            return
        }
        vm.settingsStore.update { it.copy(voiceWakeEnabled = enable) }
        if (enable) {
            VoiceWakeService.start(context)
        } else {
            VoiceWakeService.stop(context)
        }
    }

    val todayFormatted = remember {
        LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d"))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                title = {
                    Column {
                        Text(
                            text = "ScatterMaster",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = "$todayFormatted · ${allCaptures.size} captured",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    val isListening = voiceWakeState.mode == VoiceWakeMode.LISTENING_FOR_WAKE ||
                        voiceWakeState.mode == VoiceWakeMode.CAPTURING_THOUGHT
                    Surface(
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .clickable { toggleVoiceWake(!settings.voiceWakeEnabled) },
                        color = if (isListening) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                                contentDescription = "Toggle voice wake",
                                tint = if (isListening) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (isListening) "Armed" else "Wake",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isListening) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    IconButton(onClick = { showIngestSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = "Ingest media and external text",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = {
                            val next = if (isDarkTheme) ThemePreference.LIGHT else ThemePreference.DARK
                            vm.setThemePreference(next)
                        },
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle light or dark theme",
                        )
                    }
                    IconButton(onClick = { showCaptureSetup = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Control Panel & Setup",
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    startVoiceInSheet = false
                    quickCaptureSource = CaptureSource.MANUAL
                },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Quick notepad")
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                ScatterTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { activeTab = tab },
                        alwaysShowLabel = true,
                        icon = {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label,
                            )
                        },
                        label = {
                            Text(tab.label, style = MaterialTheme.typography.labelSmall)
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(innerPadding),
        ) {
            when (activeTab) {
                ScatterTab.STREAM -> StreamScreen(
                    captures = filteredCaptures,
                    searchQuery = searchQuery,
                    activeFilter = activeFilter,
                    synthesisReport = synthesisReport,
                    isSynthesizing = isSynthesizing,
                    onSearchChange = vm::setSearchQuery,
                    onFilterChange = vm::setStreamFilter,
                    onInspectTrace = { inspectedTraceItem = it },
                    onToggleNotebookSync = { entry -> vm.toggleNotebookSync(entry) },
                    onDeleteCapture = vm::deleteCapture,
                    onRunSynthesis = vm::runAiSynthesis,
                    onOpenQuickCapture = {
                        startVoiceInSheet = false
                        quickCaptureSource = CaptureSource.MANUAL
                    },
                )
                ScatterTab.RITUALS -> RitualsScreen(
                    rituals = rituals,
                    todayCheckIns = todayCheckIns,
                    onCreateRitual = vm::createRitual,
                    onToggleActive = vm::toggleRitualActive,
                    onDeleteRitual = vm::deleteRitual,
                    onRecordCheckIn = vm::recordCheckIn,
                )
                ScatterTab.REWARDS -> RewardsScreen(
                    rewards = rewards,
                    rituals = rituals,
                    onCreateReward = vm::createReward,
                    onIncrementStep = vm::incrementMilestoneStep,
                    onClaimReward = vm::claimReward,
                    onDeleteReward = vm::deleteReward,
                )
                ScatterTab.RHYTHM -> RhythmBridgeScreen(
                    analytics = analytics,
                    captures = allCaptures,
                    synthesisReport = synthesisReport,
                    isSynthesizing = isSynthesizing,
                    defaultPageRef = settings.defaultNotebookPage,
                    onDefaultPageRefChange = { page ->
                        vm.settingsStore.update { it.copy(defaultNotebookPage = page) }
                    },
                    onToggleNotebookSync = { entry, pageRef -> vm.toggleNotebookSync(entry, pageRef) },
                    onRunSynthesis = vm::runAiSynthesis,
                    buildExportText = vm::buildExportText,
                )
            }
        }
    }

    val openSource = quickCaptureSource
    if (openSource != null) {
        ModalBottomSheet(
            onDismissRequest = { quickCaptureSource = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            QuickCaptureSheet(
                initialSource = openSource,
                appSettings = settings,
                startVoiceImmediately = startVoiceInSheet,
                hasMicPermission = hasMicPermission,
                onRequestMicPermission = { requestCapturePermissions() },
                onSave = { text, source, device, wavPath, sttEngine ->
                    vm.captureThought(
                        text = text,
                        source = source,
                        audioDeviceName = device,
                        bucketOverride = null,
                        audioFilePath = wavPath,
                        transcriptionEngine = sttEngine,
                    )
                    quickCaptureSource = null
                },
                onDismiss = { quickCaptureSource = null },
            )
        }
    }

    if (showIngestSheet) {
        ModalBottomSheet(
            onDismissRequest = { showIngestSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            IngestSheet(
                onExtractImage = vm::extractImageOcr,
                onExtractVideo = vm::extractVideoNote,
                previewClassify = vm::previewClassify,
                previewPlacement = vm::previewDateAndPlacement,
                onImportThought = { text, source, mediaSummary, bucketOverride ->
                    vm.captureThought(
                        text = text,
                        source = source,
                        audioDeviceName = null,
                        bucketOverride = bucketOverride,
                        resolveDatesAndPlacement = true,
                        mediaSummary = mediaSummary,
                    )
                    showIngestSheet = false
                },
                onDismiss = { showIngestSheet = false },
            )
        }
    }

    val traceItem = inspectedTraceItem
    if (traceItem != null) {
        val liveItem = allCaptures.firstOrNull { it.entry.id == traceItem.entry.id } ?: traceItem
        ModalBottomSheet(
            onDismissRequest = { inspectedTraceItem = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            TraceInspectorSheet(
                item = liveItem,
                allCaptures = allCaptures,
                hasVerifiedAi = settings.hasAnyVerifiedAi,
                onInspectLinkedCapture = { linked -> inspectedTraceItem = linked },
                onOverrideBucket = { nextBucket ->
                    vm.overrideBucket(liveItem.entry.id, nextBucket)
                },
                onReclassifyWithAi = {
                    vm.reclassifyEntry(liveItem.entry.id)
                },
                onPromoteToRitual = {
                    vm.promoteToRitual(liveItem.entry)
                    inspectedTraceItem = null
                },
                onPromoteToReward = {
                    vm.promoteToReward(
                        entry = liveItem.entry,
                        milestoneTitle = "Complete linked core milestone",
                        targetSteps = 3,
                        linkedRitualId = rituals.firstOrNull()?.id,
                    )
                    inspectedTraceItem = null
                },
                onDismiss = { inspectedTraceItem = null },
            )
        }
    }

    if (showCaptureSetup) {
        ModalBottomSheet(
            onDismissRequest = { showCaptureSetup = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            CaptureSetupSheet(
                settings = settings,
                voiceWakeState = voiceWakeState,
                isSyncing = isSyncing,
                hasMicPermission = hasMicPermission,
                hasNotificationPermission = hasNotificationPermission,
                hasBluetoothPermission = hasBluetoothPermission,
                hasOverlayPermission = hasOverlayPermission,
                localSttModels = localSttModels,
                localSttInstallStates = localSttInstallStates,
                isRefreshingSttCatalog = isRefreshingSttCatalog,
                sttCatalogStatus = sttCatalogStatus,
                isVerifyingSttKey = isVerifyingSttKey,
                isVerifyingAiKey = isVerifyingAiKey,
                isVerifyingPicovoice = isVerifyingPicovoice,
                localLlmInstallStates = localLlmInstallStates,
                isVerifyingLocalLlm = isVerifyingLocalLlm,
                kwsInstallState = kwsInstallState,
                onRequestCapturePermissions = { requestCapturePermissions() },
                onToggleVoiceWake = { toggleVoiceWake(it) },
                onSetTheme = vm::setThemePreference,
                onSetDesignPreset = vm::setDesignPreset,
                onSetBubbleSize = vm::setFloatingBubbleSize,
                onSetBubbleStyle = vm::setFloatingBubbleStyle,
                onSetShakeToWake = vm::setShakePhoneToWakeBubble,
                onWakeSnoozedBubbleNow = vm::wakeSnoozedBubbleNow,
                onSetWakeListenMode = vm::setWakeListenMode,
                onStartTimedWakeSession = vm::startTimedWakeSession,
                onInstallKwsWakeModel = vm::installKwsWakeModel,
                onUninstallKwsWakeModel = vm::uninstallKwsWakeModel,
                onSetTranscriptionMode = vm::setTranscriptionMode,
                onVerifyAndSaveSttKey = vm::verifyAndSaveTranscriptionKey,
                onVerifyPicovoiceKey = vm::verifyPicovoiceAccessKey,
                onRefreshSttCatalog = vm::refreshDynamicSttCatalog,
                onDownloadLocalSttModel = vm::downloadLocalSttModel,
                onCancelLocalSttDownload = vm::cancelLocalSttDownload,
                onSelectLocalSttModel = vm::selectLocalSttModel,
                onUninstallLocalSttModel = vm::uninstallLocalSttModel,
                onSetAiEngineMode = vm::setAiEngineMode,
                onVerifyAndFetchAiModels = vm::verifyAndFetchAiModels,
                onSelectAiModel = vm::selectAiModel,
                onSelectLocalLlm = vm::selectLocalLlmModel,
                onDownloadLocalLlmModel = vm::downloadLocalLlmModel,
                onCancelLocalLlmDownload = vm::cancelLocalLlmDownload,
                onUninstallLocalLlmModel = vm::uninstallLocalLlmModel,
                onVerifyLocalLlm = vm::verifyLocalLlm,
                onRewordingChange = vm::setRewordingEnabled,
                onReclassifyPending = vm::reclassifyPendingWithAi,
                onOpenOnboardingWizard = {
                    showCaptureSetup = false
                    forceShowOnboarding = true
                },
                onStartGoogleOAuth = vm::startGoogleOAuth,
                onSyncNow = vm::syncNow,
                onSignOutGoogle = vm::signOutGoogle,
                onSetAutoSyncPrefs = vm::setAutoSyncPreferences,
                onUpdateSettings = vm.settingsStore::update,
                onDismiss = { showCaptureSetup = false },
            )
        }
    }

    if (!settings.onboardingCompleted || forceShowOnboarding) {
        OnboardingWizardDialog(
            settings = settings,
            hasMicPermission = hasMicPermission,
            hasNotificationPermission = hasNotificationPermission,
            hasBluetoothPermission = hasBluetoothPermission,
            hasOverlayPermission = hasOverlayPermission,
            isVerifyingSttKey = isVerifyingSttKey,
            isVerifyingAiKey = isVerifyingAiKey,
            isVerifyingPicovoice = isVerifyingPicovoice,
            isSyncing = isSyncing,
            kwsInstallState = kwsInstallState,
            localSttModels = localSttModels,
            localSttInstallStates = localSttInstallStates,
            onRefreshPermissions = { permissionTick++ },
            onRequestRuntimePermissions = { requestCapturePermissions() },
            onVerifyAndSaveSttKey = vm::verifyAndSaveTranscriptionKey,
            onVerifyAndFetchAiModels = vm::verifyAndFetchAiModels,
            onSelectAiModel = vm::selectAiModel,
            onVerifyPicovoiceKey = vm::verifyPicovoiceAccessKey,
            onSelectLocalSttModel = vm::selectLocalSttModel,
            onDownloadLocalSttModel = vm::downloadLocalSttModel,
            onSetTranscriptionMode = vm::setTranscriptionMode,
            onSetAiEngineMode = vm::setAiEngineMode,
            onInstallKwsWakeModel = vm::installKwsWakeModel,
            onSetWakeMode = vm::setWakeListenMode,
            onStartTimedWakeSession = vm::startTimedWakeSession,
            onStartGoogleOAuth = vm::startGoogleOAuth,
            onSyncNow = vm::syncNow,
            onSetAutoSyncPrefs = vm::setAutoSyncPreferences,
            onUpdateSettings = vm.settingsStore::update,
            onFinishOnboarding = {
                forceShowOnboarding = false
                vm.settingsStore.update { it.copy(onboardingCompleted = true) }
            },
        )
    }
}
