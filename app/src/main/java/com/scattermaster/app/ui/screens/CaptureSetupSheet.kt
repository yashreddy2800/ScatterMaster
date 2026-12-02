package com.scattermaster.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.scattermaster.app.ai.LocalLlmEngine
import com.scattermaster.app.ai.LocalLlmInstallState
import com.scattermaster.app.ai.LocalLlmModelSpec
import com.scattermaster.app.capture.PermissionNavigator
import com.scattermaster.app.capture.QuickCaptureActivity
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.capture.VoiceWakeService
import com.scattermaster.app.capture.VoiceWakeUiState
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.DesignPreset
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.model.WakeListenMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.KwsInstallState
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.ui.components.BubbleStylePickerSection
import com.scattermaster.app.ui.components.ProviderDirectorySection
import com.scattermaster.app.ui.theme.MdSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureSetupSheet(
    settings: AppSettings,
    voiceWakeState: VoiceWakeUiState,
    isSyncing: Boolean,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    localSttModels: List<LocalModelSpec>,
    localSttInstallStates: Map<String, ModelInstallState>,
    isRefreshingSttCatalog: Boolean,
    sttCatalogStatus: String,
    isVerifyingSttKey: Boolean,
    isVerifyingAiKey: Boolean,
    isVerifyingPicovoice: Boolean,
    localLlmInstallStates: Map<String, LocalLlmInstallState>,
    isVerifyingLocalLlm: Boolean,
    kwsInstallState: KwsInstallState,
    onRequestCapturePermissions: () -> Unit,
    onToggleVoiceWake: (Boolean) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    onSetDesignPreset: (DesignPreset) -> Unit,
    onSetBubbleSize: (Float) -> Unit,
    onSetBubbleStyle: (FloatingBubbleStyle) -> Unit,
    onSetShakeToWake: (Boolean) -> Unit,
    onWakeSnoozedBubbleNow: () -> Unit,
    onSetWakeListenMode: (WakeListenMode, Int) -> Unit,
    onStartTimedWakeSession: (Int) -> Unit,
    onInstallKwsWakeModel: () -> Unit,
    onUninstallKwsWakeModel: () -> Unit,
    onSetTranscriptionMode: (TranscriptionMode) -> Unit,
    onVerifyAndSaveSttKey: (String) -> Unit,
    onVerifyPicovoiceKey: (String) -> Unit,
    onRefreshSttCatalog: () -> Unit,
    onDownloadLocalSttModel: (LocalModelSpec) -> Unit,
    onCancelLocalSttDownload: (String) -> Unit,
    onSelectLocalSttModel: (String) -> Unit,
    onUninstallLocalSttModel: (LocalModelSpec) -> Unit,
    onSetAiEngineMode: (AiEngineMode) -> Unit,
    onVerifyAndFetchAiModels: (String, String) -> Unit,
    onSelectAiModel: (String) -> Unit,
    onSelectLocalLlm: (LocalLlmRuntimePreference, String) -> Unit,
    onDownloadLocalLlmModel: (LocalLlmModelSpec) -> Unit,
    onCancelLocalLlmDownload: (String) -> Unit,
    onUninstallLocalLlmModel: (LocalLlmModelSpec) -> Unit,
    onVerifyLocalLlm: () -> Unit,
    onRewordingChange: (Boolean, String) -> Unit,
    onReclassifyPending: () -> Unit,
    onOpenOnboardingWizard: () -> Unit,
    onStartGoogleOAuth: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onSetAutoSyncPrefs: (Boolean, Boolean, Boolean, String) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    val wakeServiceRunning by VoiceWakeService.isRunning.collectAsState()

    var sttKeyInput by remember(settings.transcriptionApiKey) { mutableStateOf(settings.transcriptionApiKey) }
    var aiKeyInput by remember(settings.aiApiKey) { mutableStateOf(settings.aiApiKey) }
    var picovoiceKeyInput by remember(settings.picovoiceAccessKey) { mutableStateOf(settings.picovoiceAccessKey) }
    var rewordPromptInput by remember(settings.rewordingCustomPrompt) { mutableStateOf(settings.rewordingCustomPrompt) }
    var clientIdInput by remember(settings.googleClientId) { mutableStateOf(settings.googleClientId) }
    var lanEndpointInput by remember(settings.lanPeerEndpoint) { mutableStateOf(settings.lanPeerEndpoint) }
    var wakePhraseInput by remember(settings.wakePhrase) { mutableStateOf(settings.wakePhrase) }
    var showLocalCatalogModal by remember { mutableStateOf(false) }
    var showGoogleGuide by remember { mutableStateOf(false) }

    val accessibilityEnabled = remember(resumeTick) { ScatterAccessibilityService.isEnabled(context) }
    val isGoogleConnected = settings.googleRefreshToken.isNotBlank() || settings.googleAccessToken.isNotBlank()
    val syncFormatter = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }
    val activeLocalModel = remember(localSttModels, settings.selectedLocalSttModelId) {
        localSttModels.firstOrNull { it.id == settings.selectedLocalSttModelId }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Control Panel & Setup",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpenOnboardingWizard) {
                    Text("Setup Wizard")
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close setup")
                }
            }
        }

        // SECTION 0: Design Control Panel (Theme + 5 Expressive Presets)
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Design Control Panel",
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                ) {
                    ThemePreference.entries.forEach { pref ->
                        FilterChip(
                            selected = settings.themePreference == pref,
                            onClick = { onSetTheme(pref) },
                            label = { Text(pref.label) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = "5 Live Material 3 Design Presets",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                ) {
                    DesignPreset.entries.forEach { preset ->
                        val picked = settings.designPreset == preset
                        Surface(
                            modifier = Modifier
                                .width(154.dp)
                                .clickable { onSetDesignPreset(preset) },
                            color = if (picked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (picked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = preset.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (picked) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // SECTION 1: Floating Bubble Size, 5 Skins & Snooze
        Text(text = "Floating Bubble & Lock-Screen Wake", style = MaterialTheme.typography.titleMedium)

        BubbleStylePickerSection(
            sizeDp = settings.floatingBubbleSizeDp,
            selectedStyle = settings.floatingBubbleStyle,
            shakeWakeEnabled = settings.shakePhoneToWakeBubble,
            onSizeChange = onSetBubbleSize,
            onStyleSelect = onSetBubbleStyle,
            onShakeWakeChange = onSetShakeToWake,
            onWakeSnoozedNow = onWakeSnoozedBubbleNow,
        )

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ToggleSettingRow(
                    title = "Show Floating Capture Bubble",
                    subtitle = if (accessibilityEnabled) "Accessibility overlay active (home, apps & lock screen)" else "Enable ScatterMaster in Accessibility Services below",
                    checked = settings.floatingBubbleEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(floatingBubbleEnabled = v) } },
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { PermissionNavigator.openAccessibilitySettings(context) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Accessibility Bubble", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { PermissionNavigator.openAppDetails(context) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("App Info (Restricted)", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (!hasMicPermission || !hasNotificationPermission || !hasBluetoothPermission) {
                    Button(onClick = onRequestCapturePermissions, modifier = Modifier.fillMaxWidth()) {
                        Text("Grant Mic, Notifications & Earbuds")
                    }
                }
            }
        }

        // Lock-Screen KWS & 10,000 mAh Battery-Safe Timed Session
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ToggleSettingRow(
                    title = "Hands-Free \"Hey Notepad\" / \"Hey Notebook\"",
                    subtitle = voiceWakeState.statusMessage,
                    checked = settings.voiceWakeEnabled,
                    onCheckedChange = onToggleVoiceWake,
                )

                Text(
                    text = "Wake Mode (10,000 mAh Battery Protection)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                WakeListenMode.entries.forEach { mode ->
                    val picked = settings.wakeListenMode == mode
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSetWakeListenMode(mode, settings.timedWakeDurationMinutes) },
                        color = if (picked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (picked) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = mode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (picked) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (settings.wakeListenMode == WakeListenMode.TIMED_SESSION) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(30, 45, 60).forEach { mins ->
                            FilterChip(
                                selected = settings.timedWakeDurationMinutes == mins,
                                onClick = { onSetWakeListenMode(WakeListenMode.TIMED_SESSION, mins) },
                                label = { Text("${mins}m") },
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        FilledTonalButton(
                            onClick = {
                                if (wakeServiceRunning) {
                                    VoiceWakeService.stop(context)
                                } else {
                                    onStartTimedWakeSession(settings.timedWakeDurationMinutes)
                                }
                            },
                        ) {
                            Text(if (wakeServiceRunning) "Stop Session" else "Arm ${settings.timedWakeDurationMinutes}m")
                        }
                    }
                }

                when (kwsInstallState) {
                    is KwsInstallState.Installed -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Lock-screen KWS Model (15 MB): Installed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            TextButton(onClick = onUninstallKwsWakeModel) {
                                Text("Remove", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    is KwsInstallState.Downloading -> {
                        LinearProgressIndicator(progress = { kwsInstallState.progressFraction }, modifier = Modifier.fillMaxWidth())
                        Text(kwsInstallState.status, style = MaterialTheme.typography.labelSmall)
                    }
                    else -> {
                        OutlinedButton(onClick = onInstallKwsWakeModel, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Install Lock-Screen \"Hey Notepad\" Model (15 MB)")
                        }
                    }
                }

                ToggleSettingRow(
                    title = "Auto-pause & resume music on capture",
                    subtitle = "Requests audio focus while speaking, resumes cleanly after",
                    checked = settings.pauseMusicOnCapture,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(pauseMusicOnCapture = v, autoResumeMusicAfterCapture = v) } },
                )
                ToggleSettingRow(
                    title = "Prefer connected Bluetooth earbuds",
                    subtitle = "Routes mic through earbuds cleanly",
                    checked = settings.preferEarbudsMic,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(preferEarbudsMic = v, cloudEarbudRoutingPrimary = v) } },
                )

                OutlinedTextField(
                    value = wakePhraseInput,
                    onValueChange = {
                        wakePhraseInput = it
                        onUpdateSettings { s -> s.copy(wakePhrase = it) }
                    },
                    label = { Text("Primary wake phrase (plus \"Hey Notebook\", stop: \"Stop Notepad\")") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            QuickCaptureActivity.createIntent(
                                context,
                                source = CaptureSource.FLOATING_BUBBLE,
                                startVoiceImmediately = true,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Test Assistant Pop-Up, Rewording & 5s Review")
                }
            }
        }

        // SECTION 2: Cloud Providers Directory + Engine 1 (Speech STT)
        Text(text = "Speech & AI Engines", style = MaterialTheme.typography.titleMedium)

        ProviderDirectorySection(initiallyExpanded = false)

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "1. Speech Transcription Engine (Engine 1)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TranscriptionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.transcriptionMode == mode,
                            onClick = { onSetTranscriptionMode(mode) },
                            label = {
                                Text(if (mode == TranscriptionMode.CLOUD_API) "Cloud API Key" else "Local On-Device")
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (settings.transcriptionMode == TranscriptionMode.CLOUD_API) {
                    OutlinedTextField(
                        value = sttKeyInput,
                        onValueChange = {
                            sttKeyInput = it
                            onUpdateSettings { s ->
                                s.copy(
                                    transcriptionApiKey = it.trim(),
                                    transcriptionVerified = false,
                                    transcriptionDetectedModel = "",
                                    transcriptionVerifyStatus = "Not detected (tap Verify & Test Audio)",
                                )
                            }
                        },
                        label = { Text("Paste STT Key (Groq gsk_... / Gemini / OpenAI)") },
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
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            Text("  Sending real WAV audio probe...")
                        } else {
                            Text("Verify & Test Real Audio Transcription")
                        }
                    }
                    Text(
                        text = if (settings.transcriptionVerified && settings.transcriptionDetectedModel.isNotBlank()) {
                            "Detected & Verified: ${settings.transcriptionDetectedProvider.displayName} · ${settings.transcriptionDetectedModel}"
                        } else {
                            settings.transcriptionVerifyStatus.ifBlank { "Not detected" }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (settings.transcriptionVerified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val activeInstalled = activeLocalModel != null &&
                        localSttInstallStates[activeLocalModel.id] is ModelInstallState.Installed
                    Text(
                        text = if (activeInstalled && activeLocalModel != null) {
                            "Active Local Model: ${activeLocalModel.name} (${activeLocalModel.displaySizeLabel})"
                        } else {
                            "Select Built-In Continuous SpeechRecognizer or download Sherpa-ONNX / Picovoice Cheetah models on demand."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (activeInstalled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = { showLocalCatalogModal = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Browse All On-Device Models (${localSttModels.size} available)")
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    OutlinedTextField(
                        value = picovoiceKeyInput,
                        onValueChange = { picovoiceKeyInput = it },
                        label = { Text("Picovoice AccessKey (for Cheetah .pv models)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { onVerifyPicovoiceKey(picovoiceKeyInput) },
                        enabled = picovoiceKeyInput.isNotBlank() && !isVerifyingPicovoice,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isVerifyingPicovoice) "Checking license..." else "Verify Picovoice AccessKey")
                    }
                    Text(
                        text = settings.picovoiceVerifyStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.picovoiceVerified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // SECTION 3: Engine 2 (AI Judgment + Rewording)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "2. AI Judgment & Rewording Engine (Engine 2)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )

                ToggleSettingRow(
                    title = "Rewording Enabled (Post-Stop Polish)",
                    subtitle = "Fixes punctuation, casing & contextual errors before 5s review",
                    checked = settings.rewordingEnabled,
                    onCheckedChange = { onRewordingChange(it, rewordPromptInput) },
                )

                AnimatedVisibility(visible = settings.rewordingEnabled) {
                    OutlinedTextField(
                        value = rewordPromptInput,
                        onValueChange = {
                            rewordPromptInput = it
                            onRewordingChange(true, it)
                        },
                        label = { Text("Optional rewording style instruction") },
                        placeholder = { Text("e.g., Keep concise, bullet long lists") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiEngineMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.aiEngineMode == mode,
                            onClick = { onSetAiEngineMode(mode) },
                            label = {
                                Text(if (mode == AiEngineMode.CLOUD_API) "Cloud AI (Rec.)" else "Local LLM (Opt.)")
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (settings.aiEngineMode == AiEngineMode.CLOUD_API) {
                    OutlinedTextField(
                        value = aiKeyInput,
                        onValueChange = {
                            aiKeyInput = it
                            onUpdateSettings { s ->
                                s.copy(
                                    aiApiKey = it.trim(),
                                    aiVerified = false,
                                    aiVerifyStatus = "Not detected (tap Verify Key)",
                                )
                            }
                        },
                        label = { Text("Paste AI API Key (Groq gsk_... / Gemini AIza... / OpenRouter)") },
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
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            Text("  Testing AI judgment & models...")
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("  Verify Key & Load Available Models")
                        }
                    }
                    Text(
                        text = if (settings.aiVerified && settings.aiSelectedModel.isNotBlank()) {
                            "Verified: ${settings.aiDetectedProvider.displayName} · ${settings.aiSelectedModel}"
                        } else {
                            settings.aiVerifyStatus.ifBlank { "Not detected" }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (settings.aiVerified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (settings.aiVerified && settings.aiAvailableModels.isNotEmpty()) {
                        Text(
                            text = "Select Model (${settings.aiAvailableModels.size} from your key):",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            settings.aiAvailableModels.take(18).forEach { modelId ->
                                FilterChip(
                                    selected = modelId == settings.aiSelectedModel,
                                    onClick = { onSelectAiModel(modelId) },
                                    label = { Text(modelId, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Uses ~0.75-3.1 GB RAM briefly while classifying",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LocalLlmRuntimePreference.entries.forEach { pref ->
                            FilterChip(
                                selected = settings.localLlmPreference == pref,
                                onClick = { onSelectLocalLlm(pref, settings.selectedLocalLlmModelId) },
                                label = {
                                    Text(
                                        if (pref == LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO) "Gemini Nano" else "LiteRT-LM",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (settings.localLlmPreference == LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND) {
                        LocalLlmEngine.CURATED_LLM_CATALOG.forEach { spec ->
                            val st = localLlmInstallStates[spec.id] ?: LocalLlmInstallState.NotInstalled
                            val picked = spec.id == settings.selectedLocalLlmModelId
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "${spec.name} · ${spec.displaySizeLabel} (~${spec.ramEstimateMb} MB RAM)",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    )
                                    when (st) {
                                        is LocalLlmInstallState.Downloading -> {
                                            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(st.status, style = MaterialTheme.typography.labelSmall)
                                                TextButton(onClick = { onCancelLocalLlmDownload(spec.id) }) { Text("Cancel") }
                                            }
                                        }
                                        LocalLlmInstallState.Installed -> {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                TextButton(onClick = { onSelectLocalLlm(LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND, spec.id) }) {
                                                    Text(if (picked) "Selected" else "Use Model")
                                                }
                                                IconButton(onClick = { onUninstallLocalLlmModel(spec) }) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                        is LocalLlmInstallState.Failed -> {
                                            OutlinedButton(onClick = { onDownloadLocalLlmModel(spec) }) { Text("Retry") }
                                        }
                                        LocalLlmInstallState.NotInstalled -> {
                                            OutlinedButton(onClick = { onDownloadLocalLlmModel(spec) }) {
                                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Text(" Download (${spec.displaySizeLabel})")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Button(onClick = onVerifyLocalLlm, enabled = !isVerifyingLocalLlm, modifier = Modifier.fillMaxWidth()) {
                        Text(if (isVerifyingLocalLlm) "Testing Local LLM..." else "Verify Local LLM Inference")
                    }
                    Text(
                        text = settings.localLlmVerifyStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.localLlmVerified) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (settings.hasAnyVerifiedAi) {
                    OutlinedButton(onClick = onReclassifyPending, modifier = Modifier.fillMaxWidth()) {
                        Text("Re-analyze pending notes with verified AI Engine")
                    }
                }
            }
        }

        // SECTION 4: Dedicated Google Account Sign-In & Auto-Sync
        Text(text = "Accounts & Multi-Device Auto-Sync", style = MaterialTheme.typography.titleMedium)

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = if (isGoogleConnected) Icons.Rounded.CloudDone else Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = if (isGoogleConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = if (isGoogleConnected) {
                                settings.googleAccountEmail.ifBlank { "Connected Google Account" }
                            } else {
                                "Google Drive Sync (Android <-> macOS)"
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        val syncStamp = if (settings.lastCloudSyncEpochMs > 0L) {
                            "Last sync: ${syncFormatter.format(Instant.ofEpochMilli(settings.lastCloudSyncEpochMs).atZone(ZoneId.systemDefault()))}"
                        } else {
                            settings.lastSyncStatus
                        }
                        Text(text = syncStamp, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (!isGoogleConnected) {
                    Button(
                        onClick = {
                            if (clientIdInput.isBlank()) showGoogleGuide = true
                            else onStartGoogleOAuth(clientIdInput)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Continue with Google")
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onSyncNow, enabled = !isSyncing, modifier = Modifier.weight(1f)) {
                            Text(if (isSyncing) "Syncing..." else "Sync Now")
                        }
                        TextButton(onClick = onSignOutGoogle) {
                            Text("Sign out", color = MaterialTheme.colorScheme.error)
                        }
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
                        text = "First-time Google Sign-In Client ID (3 steps)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(if (showGoogleGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                }

                AnimatedVisibility(visible = showGoogleGuide || clientIdInput.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "1. Open console.cloud.google.com -> Credentials -> Create OAuth Client ID.\n" +
                                "2. Redirect callback: com.scattermaster.app://oauth2redirect\n" +
                                "3. Paste Client ID below and tap Continue with Google.",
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

                ToggleSettingRow(
                    title = "Auto-sync after every capture",
                    subtitle = "Queues background WorkManager sync as soon as you save",
                    checked = settings.autoSyncOnCapture,
                    onCheckedChange = {
                        onSetAutoSyncPrefs(it, settings.periodicSyncEnabled, settings.lanSyncEnabled, lanEndpointInput)
                    },
                )
                ToggleSettingRow(
                    title = "Periodic 15-minute background sync",
                    subtitle = "Automatically keeps macOS & Android aligned",
                    checked = settings.periodicSyncEnabled,
                    onCheckedChange = {
                        onSetAutoSyncPrefs(settings.autoSyncOnCapture, it, settings.lanSyncEnabled, lanEndpointInput)
                    },
                )
                ToggleSettingRow(
                    title = "Zero-Setup Wi-Fi / LAN Peer Auto-Sync",
                    subtitle = "Direct local HTTP sync with macOS companion on same Wi-Fi",
                    checked = settings.lanSyncEnabled,
                    onCheckedChange = {
                        onSetAutoSyncPrefs(settings.autoSyncOnCapture, settings.periodicSyncEnabled, it, lanEndpointInput)
                    },
                )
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

        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Done")
        }
        Spacer(modifier = Modifier.height(24.dp))
    }

    if (showLocalCatalogModal) {
        ModalBottomSheet(
            onDismissRequest = { showLocalCatalogModal = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            LocalModelCatalogSheet(
                models = localSttModels,
                installStates = localSttInstallStates,
                selectedModelId = settings.selectedLocalSttModelId,
                isRefreshingCatalog = isRefreshingSttCatalog,
                catalogStatusMessage = sttCatalogStatus,
                onRefreshCatalog = onRefreshSttCatalog,
                onDownload = onDownloadLocalSttModel,
                onCancelDownload = onCancelLocalSttDownload,
                onSelectActive = onSelectLocalSttModel,
                onUninstall = onUninstallLocalSttModel,
                onDismiss = { showLocalCatalogModal = false },
            )
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
