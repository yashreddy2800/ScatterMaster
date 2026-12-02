package com.scattermaster.app.ui.screens

import android.content.Intent
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.scattermaster.app.capture.PermissionNavigator
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.KwsInstallState
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.ui.components.ProviderDirectorySection
import com.scattermaster.app.ui.theme.MdSpacing

@Composable
fun OnboardingWizardDialog(
    settings: AppSettings,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    isVerifyingSttKey: Boolean,
    isVerifyingAiKey: Boolean,
    isVerifyingPicovoice: Boolean,
    isSyncing: Boolean,
    kwsInstallState: KwsInstallState,
    localSttModels: List<LocalModelSpec>,
    localSttInstallStates: Map<String, ModelInstallState>,
    onRefreshPermissions: () -> Unit,
    onRequestRuntimePermissions: () -> Unit,
    onVerifyAndSaveSttKey: (String) -> Unit,
    onVerifyAndFetchAiModels: (String, String) -> Unit,
    onSelectAiModel: (String) -> Unit,
    onVerifyPicovoiceKey: (String) -> Unit,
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
    var liveRefreshTick by remember { mutableIntStateOf(0) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        liveRefreshTick++
        onRefreshPermissions()
    }

    val assistantRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        liveRefreshTick++
        onRefreshPermissions()
    }

    val accessibilityEnabled = remember(liveRefreshTick) { ScatterAccessibilityService.isEnabled(context) }
    val batteryUnrestricted = remember(liveRefreshTick) {
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val assistantHeld = remember(liveRefreshTick) { PermissionNavigator.isAssistantRoleHeld(context) }

    var sttKeyInput by remember(settings.transcriptionApiKey) { mutableStateOf(settings.transcriptionApiKey) }
    var aiKeyInput by remember(settings.aiApiKey) { mutableStateOf(settings.aiApiKey) }
    var picovoiceInput by remember(settings.picovoiceAccessKey) { mutableStateOf(settings.picovoiceAccessKey) }
    var clientIdInput by remember(settings.googleClientId) { mutableStateOf(settings.googleClientId) }
    var lanEndpointInput by remember(settings.lanPeerEndpoint) { mutableStateOf(settings.lanPeerEndpoint) }
    var aiModelDropdownOpen by remember { mutableStateOf(false) }
    var showGoogleGuide by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onFinishOnboarding,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "ScatterMaster Setup",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = when (stepIndex) {
                                0 -> "Step 1 of 3 · Permissions, Lock-Screen Bubble & Wake"
                                1 -> "Step 2 of 3 · Cloud API Keys, Rewording & Local Models"
                                else -> "Step 3 of 3 · Google Sign-In & Auto-Sync"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { (stepIndex + 1) / 3f },
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                when (stepIndex) {
                    0 -> {
                        OnboardingPermissionCard(
                            stepTitle = "1. Mic, Notifications & Bluetooth Earbuds",
                            subtitle = "Required for Floating Bubble capture, Timed lock-screen \"Hey Notepad\", and earbud mic routing.",
                            isDone = hasMicPermission && hasNotificationPermission && hasBluetoothPermission,
                            actionLabel = "Grant Permissions",
                            secondaryLabel = "Open App Info",
                            onAction = onRequestRuntimePermissions,
                            onSecondary = { PermissionNavigator.openAppDetails(context) },
                        )

                        OnboardingPermissionCard(
                            stepTitle = "2. Floating Capture Bubble (Lock Screen & Apps)",
                            subtitle = "Enable ScatterMaster under Accessibility Services. On Android 13+ sideloaded APKs, tap 'Open App Info' -> top-right 3 dots -> Allow restricted settings first.",
                            isDone = accessibilityEnabled,
                            actionLabel = "Enable Floating Bubble",
                            secondaryLabel = "Open App Info (Restricted)",
                            onAction = { PermissionNavigator.openAccessibilitySettings(context) },
                            onSecondary = { PermissionNavigator.openAppDetails(context) },
                        )

                        OnboardingPermissionCard(
                            stepTitle = "3. Display Over Apps & Unrestricted Battery",
                            subtitle = "Keeps system capture overlay reliable and prevents aggressive battery savers from killing active listeners.",
                            isDone = hasOverlayPermission && batteryUnrestricted,
                            actionLabel = if (!hasOverlayPermission) "Allow Display Over Apps" else "Allow Unrestricted Battery",
                            secondaryLabel = if (!hasOverlayPermission && !batteryUnrestricted) "Battery Settings" else null,
                            onAction = {
                                if (!hasOverlayPermission) PermissionNavigator.openOverlaySettings(context)
                                else PermissionNavigator.openBatteryOptimizationSettings(context)
                            },
                            onSecondary = { PermissionNavigator.openBatteryOptimizationSettings(context) },
                        )

                        OnboardingPermissionCard(
                            stepTitle = "4. Digital Assistant & Lock-Screen \"Hey Notepad\"",
                            subtitle = "Optional system Digital Assistant shortcut + battery-safe Timed 15 MB KWS model (~1.5–3%/hr only during shower/dishes sessions).",
                            isDone = assistantHeld && kwsInstallState is KwsInstallState.Installed,
                            actionLabel = if (assistantHeld) "Assistant Role Active" else "Set Default Assistant",
                            secondaryLabel = when (kwsInstallState) {
                                is KwsInstallState.Installed -> "Start ${settings.timedWakeDurationMinutes}m Session"
                                is KwsInstallState.Downloading -> "Downloading KWS..."
                                else -> "Install 15 MB Wake Model"
                            },
                            onAction = {
                                PermissionNavigator.openDigitalAssistantSetup(context) { intent ->
                                    assistantRoleLauncher.launch(intent)
                                }
                            },
                            onSecondary = {
                                if (kwsInstallState is KwsInstallState.Installed) {
                                    onSetWakeMode(WakeListenMode.TIMED_SESSION, settings.timedWakeDurationMinutes)
                                    onStartTimedWakeSession(settings.timedWakeDurationMinutes)
                                } else {
                                    onInstallKwsWakeModel()
                                }
                            },
                        )
                    }

                    1 -> {
                        ProviderDirectorySection(initiallyExpanded = true)

                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Engine 1 · Speech Transcription Key or Local Model",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = settings.transcriptionMode == TranscriptionMode.CLOUD_API,
                                        onClick = { onSetTranscriptionMode(TranscriptionMode.CLOUD_API) },
                                        label = { Text("Cloud Key (Recommended)") },
                                    )
                                    FilterChip(
                                        selected = settings.transcriptionMode == TranscriptionMode.LOCAL_SHERPA,
                                        onClick = { onSetTranscriptionMode(TranscriptionMode.LOCAL_SHERPA) },
                                        label = { Text("Local Offline") },
                                    )
                                }

                                if (settings.transcriptionMode == TranscriptionMode.CLOUD_API) {
                                    OutlinedTextField(
                                        value = sttKeyInput,
                                        onValueChange = { sttKeyInput = it },
                                        label = { Text("Speech STT API Key (Groq gsk_... recommended)") },
                                        placeholder = { Text("gsk_... / AIza... / sk-...") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Button(
                                        onClick = { onVerifyAndSaveSttKey(sttKeyInput) },
                                        enabled = sttKeyInput.isNotBlank() && !isVerifyingSttKey,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        if (isVerifyingSttKey) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Text("  Testing real WAV transcription...")
                                        } else {
                                            Text("Auto-Detect & Run Real Audio Test")
                                        }
                                    }
                                    Text(
                                        text = if (settings.transcriptionVerified && settings.transcriptionDetectedModel.isNotBlank()) {
                                            "Verified: ${settings.transcriptionDetectedProvider.displayName} · ${settings.transcriptionDetectedModel}"
                                        } else {
                                            settings.transcriptionVerifyStatus
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (settings.transcriptionVerified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    val nativeSpec = localSttModels.firstOrNull { it.id == "android-native-speech-continuous" }
                                    val cheetahSpec = localSttModels.firstOrNull { it.id == "cheetah-en" }
                                    if (nativeSpec != null) {
                                        FilledTonalButton(
                                            onClick = { onSelectLocalSttModel(nativeSpec.id) },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                if (settings.selectedLocalSttModelId == nativeSpec.id) {
                                                    "Active: Android Built-In SpeechRecognizer (0 MB)"
                                                } else {
                                                    "Use Android Built-In SpeechRecognizer (0 MB)"
                                                },
                                            )
                                        }
                                    }
                                    if (cheetahSpec != null) {
                                        OutlinedTextField(
                                            value = picovoiceInput,
                                            onValueChange = { picovoiceInput = it },
                                            label = { Text("Optional Picovoice AccessKey (for Cheetah .pv)") },
                                            visualTransformation = PasswordVisualTransformation(),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val cheetahState = localSttInstallStates[cheetahSpec.id]
                                            OutlinedButton(
                                                onClick = { onVerifyPicovoiceKey(picovoiceInput) },
                                                enabled = picovoiceInput.isNotBlank() && !isVerifyingPicovoice,
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text(if (isVerifyingPicovoice) "Checking..." else "Verify AccessKey", style = MaterialTheme.typography.labelSmall)
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    if (cheetahState is ModelInstallState.Installed) {
                                                        onSelectLocalSttModel(cheetahSpec.id)
                                                    } else {
                                                        onDownloadLocalSttModel(cheetahSpec)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Text(
                                                    when (cheetahState) {
                                                        is ModelInstallState.Installed -> "Use Cheetah EN"
                                                        is ModelInstallState.Downloading -> "${(cheetahState.progressFraction * 100).toInt()}%"
                                                        else -> "Download Cheetah (35MB)"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Engine 2 · AI Rewording, Classification & Cross-Referencing",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = settings.aiEngineMode == AiEngineMode.CLOUD_API,
                                        onClick = { onSetAiEngineMode(AiEngineMode.CLOUD_API) },
                                        label = { Text("Cloud AI (Recommended)") },
                                    )
                                    FilterChip(
                                        selected = settings.aiEngineMode == AiEngineMode.LOCAL_LLM,
                                        onClick = { onSetAiEngineMode(AiEngineMode.LOCAL_LLM) },
                                        label = { Text("Local LLM") },
                                    )
                                }

                                if (settings.aiEngineMode == AiEngineMode.CLOUD_API) {
                                    OutlinedTextField(
                                        value = aiKeyInput,
                                        onValueChange = { aiKeyInput = it },
                                        label = { Text("AI Engine API Key (Groq gsk_... or Gemini AIza...)") },
                                        visualTransformation = PasswordVisualTransformation(),
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Button(
                                        onClick = { onVerifyAndFetchAiModels(aiKeyInput, settings.aiSelectedModel) },
                                        enabled = aiKeyInput.isNotBlank() && !isVerifyingAiKey,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        if (isVerifyingAiKey) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Text("  Testing real AI classification & models...")
                                        } else {
                                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Text("  Verify Key & Test AI Judgment")
                                        }
                                    }
                                    Text(
                                        text = if (settings.aiVerified && settings.aiSelectedModel.isNotBlank()) {
                                            "Verified: ${settings.aiDetectedProvider.displayName} · ${settings.aiSelectedModel}"
                                        } else {
                                            settings.aiVerifyStatus
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (settings.aiVerified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (settings.aiVerified && settings.aiAvailableModels.isNotEmpty()) {
                                        OutlinedButton(
                                            onClick = { aiModelDropdownOpen = true },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("Model: ${settings.aiSelectedModel}")
                                        }
                                        DropdownMenu(
                                            expanded = aiModelDropdownOpen,
                                            onDismissRequest = { aiModelDropdownOpen = false },
                                        ) {
                                            settings.aiAvailableModels.take(30).forEach { m ->
                                                DropdownMenuItem(
                                                    text = { Text(m) },
                                                    onClick = {
                                                        onSelectAiModel(m)
                                                        aiModelDropdownOpen = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "On-demand Local LLM uses System Gemini Nano or downloaded .litertlm models. Manage downloads in Settings -> Engines.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "AI Rewording After Recording",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        )
                                        Text(
                                            text = "Fixes punctuation & context mistranscriptions before 5s review",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = settings.rewordingEnabled,
                                        onCheckedChange = { enabled ->
                                            onUpdateSettings { it.copy(rewordingEnabled = enabled) }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        val isGoogleConnected = settings.googleRefreshToken.isNotBlank() || settings.googleAccessToken.isNotBlank()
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
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDone,
                                        contentDescription = null,
                                        tint = if (isGoogleConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                    )
                                    Column {
                                        Text(
                                            text = if (isGoogleConnected) {
                                                "Connected: ${settings.googleAccountEmail.ifBlank { "Google Account" }}"
                                            } else {
                                                "Multi-Device Automatic Sync (Android <-> macOS)"
                                            },
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                        Text(
                                            text = settings.lastSyncStatus,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }

                                if (isGoogleConnected) {
                                    Button(
                                        onClick = onSyncNow,
                                        enabled = !isSyncing,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(if (isSyncing) "Syncing..." else "Sync with Google Drive Now")
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            if (clientIdInput.isBlank()) {
                                                showGoogleGuide = true
                                            } else {
                                                onStartGoogleOAuth(clientIdInput)
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Continue with Google")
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
                                        text = "Google Cloud Client ID setup (3 quick steps)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Icon(
                                        if (showGoogleGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }

                                AnimatedVisibility(visible = showGoogleGuide || clientIdInput.isNotBlank()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "1. In console.cloud.google.com -> Credentials -> Create OAuth Client ID (Android / Installed).\n" +
                                                "2. Use redirect scheme: com.scattermaster.app://oauth2redirect\n" +
                                                "3. Paste your Client ID below and tap Continue with Google.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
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
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Auto-sync after every capture", style = MaterialTheme.typography.bodyMedium)
                                        Text("Uploads new thoughts immediately via WorkManager", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Background 15-minute sync", style = MaterialTheme.typography.bodyMedium)
                                        Text("Keeps habits & milestone rewards in sync automatically", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(
                                        checked = settings.periodicSyncEnabled,
                                        onCheckedChange = {
                                            onSetAutoSyncPrefs(settings.autoSyncOnCapture, it, settings.lanSyncEnabled, lanEndpointInput)
                                        },
                                    )
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Zero-Setup Wi-Fi / LAN Peer Sync", style = MaterialTheme.typography.bodyMedium)
                                        Text("Optional local Mac peer endpoint on same Wi-Fi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

                Spacer(modifier = Modifier.height(MdSpacing.xs))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (stepIndex > 0) {
                        OutlinedButton(onClick = { stepIndex-- }) {
                            Text("Back")
                        }
                    } else {
                        TextButton(onClick = onFinishOnboarding) {
                            Text("Skip for Now")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (stepIndex < 2) {
                            Button(onClick = { stepIndex++ }) {
                                Text("Next Step")
                            }
                        } else {
                            Button(onClick = onFinishOnboarding) {
                                Text("Finish & Start Capturing")
                            }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onAction) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                }
                if (secondaryLabel != null && onSecondary != null) {
                    OutlinedButton(onClick = onSecondary) {
                        Text(secondaryLabel, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
