package com.scattermaster.app.ui.screens

import android.content.Intent
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.scattermaster.app.ai.CloudProviderCatalog
import com.scattermaster.app.capture.PermissionNavigator
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.HapticIntensity
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.KwsInstallState
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.ui.components.FreeProviderTipsBlock
import com.scattermaster.app.ui.components.MultiKeyManagerCard

@Composable
fun OnboardingWizardDialog(
    settings: AppSettings,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    isVerifyingSttKey: Boolean,
    isVerifyingAiKey: Boolean,
    isSyncing: Boolean,
    kwsInstallState: KwsInstallState,
    localSttModels: List<LocalModelSpec>,
    localSttInstallStates: Map<String, ModelInstallState>,
    onRefreshPermissions: () -> Unit,
    onRequestRuntimePermissions: () -> Unit,
    onVerifyAndSaveSttKey: (String) -> Unit,
    onAddBackupSttKey: (String) -> Unit,
    onRemoveSttKey: (String) -> Unit,
    onVerifyAndFetchAiModels: (String, String) -> Unit,
    onAddBackupAiKey: (String) -> Unit,
    onRemoveAiKey: (String) -> Unit,
    onSelectAiModel: (String) -> Unit,
    onAddVisionKey: (String) -> Unit,
    onRemoveVisionKey: (String) -> Unit,
    onSelectLocalSttModel: (String) -> Unit,
    onDownloadLocalSttModel: (LocalModelSpec) -> Unit,
    onSetTranscriptionMode: (TranscriptionMode) -> Unit,
    onSetAiEngineMode: (AiEngineMode) -> Unit,
    onInstallKwsWakeModel: () -> Unit,
    onSetWakeMode: (WakeListenMode, Int) -> Unit,
    onStartTimedWakeSession: (Int) -> Unit,
    onStartGoogleOAuth: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSetAutoSyncPrefs: (Boolean, Boolean, Boolean, String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onFinishOnboarding: () -> Unit,
) {
    val context = LocalContext.current
    var stepIndex by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var sttKeyInput by remember { mutableStateOf("") }
    var aiKeyInput by remember { mutableStateOf("") }
    var visionKeyInput by remember { mutableStateOf("") }
    var clientIdInput by remember(settings.googleClientId) { mutableStateOf(settings.googleClientId) }
    var lanEndpointInput by remember(settings.lanPeerEndpoint) { mutableStateOf(settings.lanPeerEndpoint) }
    var showGoogleGuide by remember { mutableStateOf(false) }

    val assistantRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { refreshTick++ }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshTick++
        onRefreshPermissions()
    }

    val accessibilityEnabled = remember(refreshTick) { ScatterAccessibilityService.isEnabled(context) }
    val batteryUnrestricted = remember(refreshTick) {
        val pm = context.getSystemService(PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }
    val assistantHeld = remember(refreshTick) { PermissionNavigator.isAssistantRoleHeld(context) }

    val sttKeyPool = remember(settings.transcriptionApiKey, settings.transcriptionApiKeys) {
        (listOf(settings.transcriptionApiKey) + settings.transcriptionApiKeys).filter { it.isNotBlank() }.distinct()
    }
    val aiKeyPool = remember(settings.aiApiKey, settings.aiApiKeys, settings.geminiApiKey) {
        (listOf(settings.aiApiKey) + settings.aiApiKeys + listOf(settings.geminiApiKey)).filter { it.isNotBlank() }.distinct()
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Pinned Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "ScatterMaster Setup",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when (stepIndex) {
                                    0 -> "Permissions, Bubble & Lock-Screen Wake"
                                    1 -> "Engines: Speech, AI Judgment & Vision"
                                    else -> "Cloud Backup & Device Sync"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = "Step ${stepIndex + 1}/3",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { (stepIndex + 1) / 3f },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // Scrollable Middle Body
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (stepIndex) {
                            0 -> {
                                val coreOk = hasMicPermission && hasNotificationPermission && hasBluetoothPermission
                                OnboardingPermissionCard(
                                    stepTitle = "1. Mic, Notifications & Earbuds",
                                    subtitle = "Required for voice notes, Bluetooth earbud routing, and Hey Notebook status alerts.",
                                    isDone = coreOk,
                                    actionLabel = if (coreOk) "Permissions Granted" else "Grant Permissions",
                                    onAction = onRequestRuntimePermissions,
                                )
                                OnboardingPermissionCard(
                                    stepTitle = "2. Floating Bubble & Lock-Screen Pop-up",
                                    subtitle = "Displays the translucent voice notepad over lock screen, home screen, and apps.",
                                    isDone = accessibilityEnabled && hasOverlayPermission,
                                    actionLabel = if (accessibilityEnabled) "Accessibility Enabled" else "Enable Accessibility",
                                    secondaryLabel = if (hasOverlayPermission) null else "Display Over Apps",
                                    onAction = { PermissionNavigator.openAccessibilitySettings(context) },
                                    onSecondary = { PermissionNavigator.openOverlaySettings(context) },
                                )
                                OnboardingPermissionCard(
                                    stepTitle = "3. Background Wake Protection",
                                    subtitle = "Prevents aggressive battery savers from killing active \"Hey Notebook\" sessions.",
                                    isDone = batteryUnrestricted,
                                    actionLabel = if (batteryUnrestricted) "Battery Unrestricted" else "Allow Background",
                                    onAction = { PermissionNavigator.openBatteryOptimizationSettings(context) },
                                )
                                OnboardingPermissionCard(
                                    stepTitle = "4. Offline \"Hey Notepad / Notebook\" Model",
                                    subtitle = if (assistantHeld) {
                                        "Default assistant active · Install free 15 MB KWS model for lock-screen sessions."
                                    } else {
                                        "Install free 15 MB wake model (~1.5%/hr during armed sessions)."
                                    },
                                    isDone = kwsInstallState is KwsInstallState.Installed,
                                    actionLabel = when (kwsInstallState) {
                                        is KwsInstallState.Installed -> "Start ${settings.timedWakeDurationMinutes}m Session"
                                        is KwsInstallState.Downloading -> "Downloading..."
                                        else -> "Install 15 MB Wake Model"
                                    },
                                    secondaryLabel = if (assistantHeld) null else "Assistant Shortcut",
                                    onAction = {
                                        if (kwsInstallState is KwsInstallState.Installed) {
                                            onSetWakeMode(WakeListenMode.TIMED_SESSION, settings.timedWakeDurationMinutes)
                                            onStartTimedWakeSession(settings.timedWakeDurationMinutes)
                                        } else {
                                            onInstallKwsWakeModel()
                                        }
                                    },
                                    onSecondary = {
                                        PermissionNavigator.openDigitalAssistantSetup(context) { intent ->
                                            assistantRoleLauncher.launch(intent)
                                        }
                                    },
                                )
                            }

                            1 -> {
                                // Engine 1
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("Engine 1 · Speech Transcription", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(
                                                selected = settings.transcriptionMode == TranscriptionMode.CLOUD_API,
                                                onClick = { onSetTranscriptionMode(TranscriptionMode.CLOUD_API) },
                                                label = { Text("Cloud API", maxLines = 1, softWrap = false) },
                                                modifier = Modifier.weight(1f),
                                            )
                                            FilterChip(
                                                selected = settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA,
                                                onClick = { onSetTranscriptionMode(TranscriptionMode.LOCAL_SHERPA) },
                                                label = { Text("Local Offline", maxLines = 1, softWrap = false) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (settings.transcriptionMode == TranscriptionMode.CLOUD_API) {
                                            MultiKeyManagerCard(
                                                title = "Speech Keys (+ adds backup rotation keys)",
                                                keys = sttKeyPool,
                                                newKeyInput = sttKeyInput,
                                                onNewKeyChange = { sttKeyInput = it },
                                                keyPlaceholder = "Groq gsk_... or Gemini AIza...",
                                                primaryActionLabel = if (isVerifyingSttKey) "Testing WAV audio..." else "Verify & Test Audio",
                                                isBusy = isVerifyingSttKey,
                                                statusText = if (settings.transcriptionVerified) {
                                                    "Verified: ${settings.transcriptionDetectedProvider.displayName}"
                                                } else {
                                                    settings.transcriptionVerifyStatus
                                                },
                                                statusPositive = settings.transcriptionVerified,
                                                onPrimaryAction = {
                                                    val k = sttKeyInput.trim().ifBlank { sttKeyPool.firstOrNull().orEmpty() }
                                                    if (k.isNotBlank()) {
                                                        onVerifyAndSaveSttKey(k)
                                                        sttKeyInput = ""
                                                    }
                                                },
                                                onAddBackupKey = onAddBackupSttKey,
                                                onRemoveKey = onRemoveSttKey,
                                            )
                                            FreeProviderTipsBlock(tips = CloudProviderCatalog.forEngine1())
                                        } else {
                                            val kroko = localSttModels.firstOrNull { it.id == "kroko-en" }
                                            val nativeSpec = localSttModels.firstOrNull { it.id == "android-native-speech-continuous" }
                                            if (nativeSpec != null) {
                                                FilledTonalButton(
                                                    onClick = { onSelectLocalSttModel(nativeSpec.id) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(
                                                        if (settings.selectedLocalSttModelId == nativeSpec.id) "Active: Android Built-In (0 MB)" else "Use Android Built-In (0 MB)",
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            if (kroko != null) {
                                                val krokoSt = localSttInstallStates[kroko.id]
                                                OutlinedButton(
                                                    onClick = {
                                                        if (krokoSt is ModelInstallState.Installed) {
                                                            onSelectLocalSttModel(kroko.id)
                                                        } else {
                                                            onDownloadLocalSttModel(kroko)
                                                        }
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(
                                                        when (krokoSt) {
                                                            is ModelInstallState.Installed -> "Use Kroko Streaming EN"
                                                            is ModelInstallState.Downloading -> "Downloading ${(krokoSt.progressFraction * 100).toInt()}%"
                                                            else -> "Download Kroko EN (${kroko.displaySizeLabel})"
                                                        },
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Engine 2
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text("Engine 2 · AI Rewording & 4-Bucket Judgment", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilterChip(
                                                selected = settings.aiEngineMode == AiEngineMode.CLOUD_API,
                                                onClick = { onSetAiEngineMode(AiEngineMode.CLOUD_API) },
                                                label = { Text("Cloud AI", maxLines = 1, softWrap = false) },
                                                modifier = Modifier.weight(1f),
                                            )
                                            FilterChip(
                                                selected = settings.aiEngineMode == AiEngineMode.LOCAL_LLM,
                                                onClick = { onSetAiEngineMode(AiEngineMode.LOCAL_LLM) },
                                                label = { Text("Local LLM", maxLines = 1, softWrap = false) },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (settings.aiEngineMode == AiEngineMode.CLOUD_API) {
                                            MultiKeyManagerCard(
                                                title = "AI Keys (+ backup failover)",
                                                keys = aiKeyPool,
                                                newKeyInput = aiKeyInput,
                                                onNewKeyChange = { aiKeyInput = it },
                                                keyPlaceholder = "Groq gsk_... or Gemini AIza...",
                                                primaryActionLabel = if (isVerifyingAiKey) "Testing AI judgment..." else "Verify Key & Fetch Models",
                                                isBusy = isVerifyingAiKey,
                                                statusText = if (settings.aiVerified && settings.aiSelectedModel.isNotBlank()) {
                                                    "Verified: ${settings.aiDetectedProvider.displayName} · ${settings.aiSelectedModel}"
                                                } else {
                                                    settings.aiVerifyStatus
                                                },
                                                statusPositive = settings.aiVerified,
                                                onPrimaryAction = {
                                                    val k = aiKeyInput.trim().ifBlank { aiKeyPool.firstOrNull().orEmpty() }
                                                    if (k.isNotBlank()) {
                                                        onVerifyAndFetchAiModels(k, settings.aiSelectedModel)
                                                        aiKeyInput = ""
                                                    }
                                                },
                                                onAddBackupKey = onAddBackupAiKey,
                                                onRemoveKey = onRemoveAiKey,
                                            )
                                            if (settings.aiAvailableModels.isNotEmpty()) {
                                                OutlinedButton(
                                                    onClick = {
                                                        val cur = settings.aiAvailableModels.indexOf(settings.aiSelectedModel)
                                                        val next = settings.aiAvailableModels[(cur + 1) % settings.aiAvailableModels.size]
                                                        onSelectAiModel(next)
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text("Model: ${settings.aiSelectedModel} (Tap to cycle)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            FreeProviderTipsBlock(tips = CloudProviderCatalog.forEngine2())
                                        } else {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                LocalLlmRuntimePreference.entries.forEach { pref ->
                                                    FilterChip(
                                                        selected = settings.localLlmPreference == pref,
                                                        onClick = { onUpdateSettings { s -> s.copy(localLlmPreference = pref) } },
                                                        label = {
                                                            Text(
                                                                if (pref == LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO) "Gemini Nano" else "LiteRT-LM",
                                                                maxLines = 1,
                                                                softWrap = false,
                                                            )
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Engine 3
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                            Text("Engine 3 · Photo & Video Notebook Import", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        }
                                        MultiKeyManagerCard(
                                            title = "Vision Keys (optional — shares Engine 2 keys automatically)",
                                            keys = settings.visionApiKeys,
                                            newKeyInput = visionKeyInput,
                                            onNewKeyChange = { visionKeyInput = it },
                                            keyPlaceholder = "Optional AIza... or gsk_...",
                                            primaryActionLabel = "Save Vision Key (${settings.effectiveVisionKeys().size} ready)",
                                            isBusy = false,
                                            statusText = "${settings.effectiveVisionKeys().size} key(s) ready for Notebook Camera & Video OCR",
                                            statusPositive = settings.effectiveVisionKeys().isNotEmpty(),
                                            onPrimaryAction = {
                                                if (visionKeyInput.isNotBlank()) {
                                                    onAddVisionKey(visionKeyInput)
                                                    visionKeyInput = ""
                                                }
                                            },
                                            onAddBackupKey = onAddVisionKey,
                                            onRemoveKey = onRemoveVisionKey,
                                        )
                                        FreeProviderTipsBlock(tips = CloudProviderCatalog.forEngine3())
                                    }
                                }
                            }

                            else -> {
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                            Column {
                                                Text("Google Drive Sync & LAN Peer", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                                Text(
                                                    text = if (settings.googleRefreshToken.isNotBlank()) {
                                                        "Connected: ${settings.googleAccountEmail}"
                                                    } else {
                                                        settings.lastSyncStatus
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        if (settings.googleRefreshToken.isNotBlank() || settings.googleAccessToken.isNotBlank()) {
                                            Button(onClick = onSyncNow, enabled = !isSyncing, modifier = Modifier.fillMaxWidth()) {
                                                Text(if (isSyncing) "Syncing..." else "Sync with Google Drive Now", maxLines = 1)
                                            }
                                        } else {
                                            Button(
                                                onClick = {
                                                    if (clientIdInput.isBlank()) showGoogleGuide = true else onStartGoogleOAuth(clientIdInput)
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text("Continue with Google", maxLines = 1)
                                            }
                                        }

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { showGoogleGuide = !showGoogleGuide },
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = if (clientIdInput.isNotBlank()) "Custom OAuth Client ID (preconfigured)" else "Google Cloud Client ID setup",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Icon(
                                                if (showGoogleGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }

                                        AnimatedVisibility(visible = showGoogleGuide || clientIdInput.isBlank()) {
                                            OutlinedTextField(
                                                value = clientIdInput,
                                                onValueChange = {
                                                    clientIdInput = it
                                                    onUpdateSettings { s -> s.copy(googleClientId = it.trim()) }
                                                },
                                                label = { Text("Google OAuth Client ID") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }

                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text("Auto-sync after every capture", style = MaterialTheme.typography.bodyMedium)
                                                Text("Uploads new thoughts via WorkManager", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Switch(
                                                checked = settings.autoSyncOnCapture,
                                                onCheckedChange = {
                                                    onSetAutoSyncPrefs(it, settings.periodicSyncEnabled, settings.lanSyncEnabled, lanEndpointInput)
                                                },
                                            )
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                Text("Zero-Setup Wi-Fi / LAN Peer Sync", style = MaterialTheme.typography.bodyMedium)
                                                Text("Optional Mac peer on same Wi-Fi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Switch(
                                                checked = settings.lanSyncEnabled,
                                                onCheckedChange = {
                                                    onSetAutoSyncPrefs(settings.autoSyncOnCapture, settings.periodicSyncEnabled, it, lanEndpointInput)
                                                },
                                            )
                                        }

                                        AnimatedVisibility(visible = settings.lanSyncEnabled) {
                                            OutlinedTextField(
                                                value = lanEndpointInput,
                                                onValueChange = {
                                                    lanEndpointInput = it
                                                    onSetAutoSyncPrefs(settings.autoSyncOnCapture, settings.periodicSyncEnabled, true, it)
                                                },
                                                label = { Text("Mac Peer LAN URL") },
                                                placeholder = { Text("http://192.168.1.42:8765") },
                                                singleLine = true,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Pinned Footer
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (stepIndex > 0) {
                            OutlinedButton(
                                onClick = { stepIndex-- },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Back", maxLines = 1, softWrap = false)
                            }
                        } else {
                            TextButton(
                                onClick = onFinishOnboarding,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Skip", maxLines = 1, softWrap = false)
                            }
                        }

                        Button(
                            onClick = {
                                if (stepIndex < 2) stepIndex++ else onFinishOnboarding()
                            },
                            modifier = Modifier.weight(1.4f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = if (stepIndex < 2) "Next Step" else "Finish Setup",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPermissionCard(
    stepTitle: String,
    subtitle: String,
    isDone: Boolean,
    actionLabel: String,
    secondaryLabel: String? = null,
    onAction: () -> Unit,
    onSecondary: (() -> Unit)? = null,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDone) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isDone) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stepTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onAction, modifier = Modifier.weight(1f)) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (secondaryLabel != null && onSecondary != null) {
                    OutlinedButton(onClick = onSecondary, modifier = Modifier.weight(1f)) {
                        Text(secondaryLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
