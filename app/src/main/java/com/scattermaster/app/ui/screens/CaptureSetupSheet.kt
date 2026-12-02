package com.scattermaster.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.scattermaster.app.ai.LocalLlmEngine
import com.scattermaster.app.ai.LocalLlmInstallState
import com.scattermaster.app.ai.LocalLlmModelSpec
import com.scattermaster.app.capture.QuickCaptureActivity
import com.scattermaster.app.capture.ScatterAccessibilityService
import com.scattermaster.app.capture.VoiceWakeMode
import com.scattermaster.app.capture.VoiceWakeUiState
import com.scattermaster.app.data.model.AiEngineMode
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.LocalLlmRuntimePreference
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.model.TranscriptionMode
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.ui.theme.ScatterColors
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
    localLlmInstallStates: Map<String, LocalLlmInstallState>,
    isVerifyingLocalLlm: Boolean,
    onRequestCapturePermissions: () -> Unit,
    onToggleVoiceWake: (Boolean) -> Unit,
    onToggleCornerOverlay: (Boolean) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    onSetTranscriptionMode: (TranscriptionMode) -> Unit,
    onVerifyAndSaveSttKey: (String) -> Unit,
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
    onReclassifyPending: () -> Unit,
    onOpenOnboardingWizard: () -> Unit,
    onStartGoogleOAuth: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current

    var sttKeyInput by remember(settings.transcriptionApiKey) { mutableStateOf(settings.transcriptionApiKey) }
    var aiKeyInput by remember(settings.aiApiKey) { mutableStateOf(settings.aiApiKey) }
    var clientIdInput by remember(settings.googleClientId) { mutableStateOf(settings.googleClientId) }
    var wakePhraseInput by remember(settings.wakePhrase) { mutableStateOf(settings.wakePhrase) }
    var showLocalCatalogModal by remember { mutableStateOf(false) }

    val accessibilityEnabled = ScatterAccessibilityService.isEnabled(context)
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
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Engines, bubble & sync",
                style = MaterialTheme.typography.headlineSmall,
                color = palette.ink,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpenOnboardingWizard) {
                    Text("Setup Wizard", color = palette.indigo)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close setup", tint = palette.graphite)
                }
            }
        }

        // Section 0: Theme switcher
        Text(text = "Appearance", style = MaterialTheme.typography.titleMedium, color = palette.ink)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemePreference.entries.forEach { pref ->
                val selected = settings.themePreference == pref
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSetTheme(pref) },
                    color = if (selected) palette.indigo else palette.canvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) palette.indigo else palette.hairline),
                ) {
                    Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = pref.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) palette.sheet else palette.ink,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 1: ENGINE 1 — Speech Transcription Engine ("Hey Notepad" & Floating Bubble)
        Text(
            text = "1. Speech Transcription Engine (\"Hey Notepad\" & Bubble)",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Choose Cloud Transcription (single pasted key — Groq recommended) or Local On-Device Sherpa-ONNX models. Inside the app, DictateKeyboard handles typing/mic directly.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.graphite,
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TranscriptionMode.entries.forEach { mode ->
                val selected = settings.transcriptionMode == mode
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSetTranscriptionMode(mode) },
                    color = if (selected) palette.indigo else palette.canvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) palette.indigo else palette.hairline),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (mode == TranscriptionMode.CLOUD_API) "Cloud API Key" else "Local On-Device",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = if (selected) palette.sheet else palette.ink,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (settings.transcriptionMode == TranscriptionMode.CLOUD_API) {
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (settings.transcriptionVerified) palette.ritualTeal else palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        label = { Text("Paste Transcription API Key (Groq gsk_... recommended)") },
                        placeholder = { Text("gsk_... / AIza... / sk-...") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onVerifyAndSaveSttKey(sttKeyInput) },
                        enabled = sttKeyInput.isNotBlank() && !isVerifyingSttKey,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo, contentColor = palette.sheet),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isVerifyingSttKey) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = palette.sheet, strokeWidth = 2.dp)
                            Text("  Sending real WAV audio probe...")
                        } else {
                            Text("Verify & Test Audio Transcription")
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (settings.transcriptionVerified) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.ritualTeal, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = if (settings.transcriptionVerified && settings.transcriptionDetectedModel.isNotBlank()) {
                                "Detected & Verified: ${settings.transcriptionDetectedProvider.displayName} · ${settings.transcriptionDetectedModel}"
                            } else {
                                settings.transcriptionVerifyStatus.ifBlank { "Not detected" }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (settings.transcriptionVerified) palette.ritualTeal else palette.graphite,
                        )
                    }
                }
            }
        } else {
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val activeInstalled = activeLocalModel != null &&
                        localSttInstallStates[activeLocalModel.id] is ModelInstallState.Installed
                    Text(
                        text = if (activeInstalled && activeLocalModel != null) {
                            "Active Local Model: ${activeLocalModel.name} (${activeLocalModel.displaySizeLabel}, ${if (activeLocalModel.trueStreaming) "True Streaming: Yes" else "Offline WAV"})"
                        } else {
                            "No local model downloaded yet. Browse the catalog to download on demand."
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = if (activeInstalled) palette.ritualTeal else palette.ink,
                    )
                    Button(
                        onClick = { showLocalCatalogModal = true },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo, contentColor = palette.sheet),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Browse All Offline Models (${localSttModels.size} available)")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 2: ENGINE 2 — Separate AI Classification & Cross-Referencing Engine
        Text(
            text = "2. AI Judgment & Cross-Referencing Engine",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Judges Daily Ritual vs. Milestone Reward by cross-referencing prior, forward, and related notes. Uses its own separate API key (Cloud AI recommended) or optional on-device Local LLM.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.graphite,
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AiEngineMode.entries.forEach { mode ->
                val selected = settings.aiEngineMode == mode
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSetAiEngineMode(mode) },
                    color = if (selected) palette.indigo else palette.canvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) palette.indigo else palette.hairline),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (mode == AiEngineMode.CLOUD_API) "Cloud AI (Rec.)" else "Local LLM (Opt.)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = if (selected) palette.sheet else palette.ink,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (settings.aiEngineMode == AiEngineMode.CLOUD_API) {
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (settings.aiVerified) palette.ritualTeal else palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = aiKeyInput,
                        onValueChange = {
                            aiKeyInput = it
                            onUpdateSettings { s ->
                                s.copy(
                                    aiApiKey = it.trim(),
                                    aiVerified = false,
                                    aiVerifyStatus = "Not detected (tap Verify & Fetch Models)",
                                )
                            }
                        },
                        label = { Text("Paste AI Engine API Key (Groq / Gemini / OpenAI / OpenRouter)") },
                        placeholder = { Text("Separate from transcription key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onVerifyAndFetchAiModels(aiKeyInput, settings.aiSelectedModel) },
                        enabled = aiKeyInput.isNotBlank() && !isVerifyingAiKey,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo, contentColor = palette.sheet),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isVerifyingAiKey) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = palette.sheet, strokeWidth = 2.dp)
                            Text("  Verifying key & fetching models...")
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
                        color = if (settings.aiVerified) palette.ritualTeal else palette.graphite,
                    )

                    if (settings.aiVerified && settings.aiAvailableModels.isNotEmpty()) {
                        Text(
                            text = "Select Model (${settings.aiAvailableModels.size} live models from your key):",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.ink,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            settings.aiAvailableModels.take(18).forEach { modelId ->
                                val picked = modelId == settings.aiSelectedModel
                                Surface(
                                    modifier = Modifier.clickable { onSelectAiModel(modelId) },
                                    color = if (picked) palette.ritualTeal else palette.sheet,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, if (picked) palette.ritualTeal else palette.hairline),
                                ) {
                                    Text(
                                        text = modelId,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (picked) palette.sheet else palette.ink,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Optional On-Demand Local LLM Section
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.rewardBrass),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.rewardBrass, modifier = Modifier.size(18.dp))
                        Text(
                            text = "High RAM & Battery Usage Warning",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.rewardBrass,
                        )
                    }
                    Text(
                        text = "On-device LLMs use ~0.75-3.1 GB RAM briefly while judging notes (they auto-unload after classifying so they don't starve Sherpa-ONNX). Smaller models have weaker cross-referencing than Cloud AI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.graphite,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LocalLlmRuntimePreference.entries.forEach { pref ->
                            val selected = settings.localLlmPreference == pref
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onSelectLocalLlm(pref, settings.selectedLocalLlmModelId) },
                                color = if (selected) palette.indigo else palette.sheet,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) palette.indigo else palette.hairline),
                            ) {
                                Box(modifier = Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (pref == LocalLlmRuntimePreference.SYSTEM_GEMINI_NANO) "Gemini Nano (AICore)" else "LiteRT-LM Downloads",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) palette.sheet else palette.ink,
                                    )
                                }
                            }
                        }
                    }

                    if (settings.localLlmPreference == LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND) {
                        LocalLlmEngine.CURATED_LLM_CATALOG.forEach { spec ->
                            val st = localLlmInstallStates[spec.id] ?: LocalLlmInstallState.NotInstalled
                            val picked = spec.id == settings.selectedLocalLlmModelId
                            Surface(
                                color = palette.sheet,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (picked) palette.ritualTeal else palette.hairline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "${spec.name} · ${spec.displaySizeLabel} (~${spec.ramEstimateMb} MB RAM)",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.ink,
                                    )
                                    Text(
                                        text = "${spec.speedNote} · ${spec.accuracyNote}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.graphite,
                                    )
                                    when (st) {
                                        is LocalLlmInstallState.Downloading -> {
                                            LinearProgressIndicator(
                                                progress = { st.progress },
                                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(st.status, style = MaterialTheme.typography.labelSmall, color = palette.indigo)
                                                TextButton(onClick = { onCancelLocalLlmDownload(spec.id) }) { Text("Cancel") }
                                            }
                                        }
                                        LocalLlmInstallState.Installed -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                TextButton(onClick = { onSelectLocalLlm(LocalLlmRuntimePreference.LITERT_LM_ON_DEMAND, spec.id) }) {
                                                    Text(if (picked) "Selected" else "Use Model", color = palette.ritualTeal)
                                                }
                                                IconButton(onClick = { onUninstallLocalLlmModel(spec) }) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = palette.crimsonNote)
                                                }
                                            }
                                        }
                                        is LocalLlmInstallState.Failed -> {
                                            Text("Error: ${st.error}", style = MaterialTheme.typography.labelSmall, color = palette.crimsonNote)
                                            OutlinedButton(onClick = { onDownloadLocalLlmModel(spec) }) {
                                                Text("Retry (${spec.displaySizeLabel})")
                                            }
                                        }
                                        LocalLlmInstallState.NotInstalled -> {
                                            OutlinedButton(onClick = { onDownloadLocalLlmModel(spec) }) {
                                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Text(" Download On-Demand (${spec.displaySizeLabel})")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onVerifyLocalLlm,
                        enabled = !isVerifyingLocalLlm,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo, contentColor = palette.sheet),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (isVerifyingLocalLlm) "Testing Local LLM..." else "Verify & Test Local LLM Inference")
                    }
                    Text(
                        text = settings.localLlmVerifyStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.localLlmVerified) palette.ritualTeal else palette.graphite,
                    )
                }
            }
        }

        if (settings.hasAnyVerifiedAi) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(onClick = onReclassifyPending, modifier = Modifier.fillMaxWidth()) {
                Text("Re-analyze pending notes with verified AI Engine")
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 3: Floating Capture Bubble, Digital Assistant & Screen-On Voice Wake
        Text(
            text = "3. Floating Bubble, Assistant Swipe & \"Hey Notepad\"",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(6.dp))

        Surface(
            color = palette.canvas,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (accessibilityEnabled) {
                        "Floating Bubble Accessibility Service: Active (visible across apps & lock screen)"
                    } else {
                        "Floating Bubble Accessibility Service: Off — tap below to enable"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = if (accessibilityEnabled) palette.ritualTeal else palette.ink,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Accessibility Bubble")
                    }
                    OutlinedButton(
                        onClick = { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Assistant Swipe")
                    }
                }
                Text(
                    text = "Voice Wake: ${voiceWakeState.statusMessage} · Route: ${voiceWakeState.activeAudioRoute}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.graphite,
                )
                if (!hasMicPermission || !hasNotificationPermission || !hasBluetoothPermission) {
                    OutlinedButton(onClick = onRequestCapturePermissions, modifier = Modifier.fillMaxWidth()) {
                        Text("Grant Mic, Notifications & Earbud Permissions")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        ToggleSettingRow(
            title = "Movable floating capture bubble",
            subtitle = "Shows quick-capture bubble on home screen, apps, and lit lock screen",
            checked = settings.floatingBubbleEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(floatingBubbleEnabled = v) } },
        )
        ToggleSettingRow(
            title = "Screen-on \"Hey Notepad\" voice wake",
            subtitle = "Listens while screen is on; pauses automatically when locked to preserve battery",
            checked = settings.voiceWakeEnabled,
            onCheckedChange = onToggleVoiceWake,
        )
        ToggleSettingRow(
            title = "Auto-pause & resume music during capture",
            subtitle = "Requests audio focus while speaking and resumes playback cleanly after",
            checked = settings.pauseMusicOnCapture,
            onCheckedChange = { v -> onUpdateSettings { it.copy(pauseMusicOnCapture = v, autoResumeMusicAfterCapture = v) } },
        )
        ToggleSettingRow(
            title = "Prefer connected Bluetooth earbuds",
            subtitle = "Routes mic through earbuds cleanly for hands-free capture",
            checked = settings.preferEarbudsMic,
            onCheckedChange = { v -> onUpdateSettings { it.copy(preferEarbudsMic = v, cloudEarbudRoutingPrimary = v) } },
        )
        ToggleSettingRow(
            title = "System-wide bottom-corner overlay strips",
            subtitle = if (hasOverlayPermission) "Extra diagonal pull triggers on bottom edges" else "Requires Display Over Other Apps permission",
            checked = settings.cornerOverlayEnabled,
            onCheckedChange = { enabled ->
                if (enabled && !hasOverlayPermission) {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                    )
                } else {
                    onToggleCornerOverlay(enabled)
                }
            },
        )
        if (settings.cornerOverlayEnabled) {
            Text(
                text = "Corner pull threshold: ${settings.cornerPullThresholdDp.toInt()} dp",
                style = MaterialTheme.typography.labelSmall,
                color = palette.graphite,
            )
            Slider(
                value = settings.cornerPullThresholdDp,
                onValueChange = { dp -> onUpdateSettings { it.copy(cornerPullThresholdDp = dp) } },
                valueRange = 36f..96f,
            )
        }
        OutlinedTextField(
            value = wakePhraseInput,
            onValueChange = {
                wakePhraseInput = it
                onUpdateSettings { s -> s.copy(wakePhrase = it) }
            },
            label = { Text("Wake phrase (hardcoded stop command: \"Stop Notepad\")") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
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
            Text("Test Assistant Pop-Up & 5-Second Review")
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 4: Google Account Sync (Android <-> macOS)
        Text(
            text = "4. Google Drive AppData Sync (Android <-> macOS)",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Surface(
            color = palette.canvas,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = if (isGoogleConnected) Icons.Rounded.CloudDone else Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = if (isGoogleConnected) palette.ritualTeal else palette.graphite,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = if (isGoogleConnected) settings.googleAccountEmail.ifBlank { "Connected Google Account" } else "Not signed in",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.ink,
                        )
                        val syncStamp = if (settings.lastCloudSyncEpochMs > 0L) {
                            "Last sync: ${syncFormatter.format(Instant.ofEpochMilli(settings.lastCloudSyncEpochMs).atZone(ZoneId.systemDefault()))}"
                        } else {
                            settings.lastSyncStatus
                        }
                        Text(text = syncStamp, style = MaterialTheme.typography.labelSmall, color = palette.graphite)
                    }
                }
                OutlinedTextField(
                    value = clientIdInput,
                    onValueChange = {
                        clientIdInput = it
                        onUpdateSettings { s -> s.copy(googleClientId = it) }
                    },
                    label = { Text("Google OAuth Client ID (Installed / Android)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isGoogleConnected) {
                        Button(
                            onClick = { onStartGoogleOAuth(clientIdInput) },
                            enabled = clientIdInput.trim().isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Connect Google Account", color = palette.sheet)
                        }
                    } else {
                        Button(
                            onClick = onSyncNow,
                            enabled = !isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.ritualTeal),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (isSyncing) "Syncing..." else "Sync now", color = palette.sheet)
                        }
                        TextButton(onClick = onSignOutGoogle) {
                            Text("Sign out", color = palette.crimsonNote)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onDismiss,
            colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Done", color = palette.sheet)
        }
        Spacer(modifier = Modifier.height(24.dp))
    }

    if (showLocalCatalogModal) {
        ModalBottomSheet(
            onDismissRequest = { showLocalCatalogModal = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.sheet,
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
    val palette = ScatterColors.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = palette.ink)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = palette.graphite)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.sheet,
                checkedTrackColor = palette.indigo,
            ),
        )
    }
}
