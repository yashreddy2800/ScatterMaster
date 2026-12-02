package com.scattermaster.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.scattermaster.app.capture.QuickCaptureActivity
import com.scattermaster.app.capture.VoiceWakeMode
import com.scattermaster.app.capture.VoiceWakeUiState
import com.scattermaster.app.capture.WakePhraseMatcher
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.ThemePreference
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.ui.theme.ScatterColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun CaptureSetupSheet(
    settings: AppSettings,
    voiceWakeState: VoiceWakeUiState,
    isSyncing: Boolean,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    onRequestCapturePermissions: () -> Unit,
    onToggleVoiceWake: (Boolean) -> Unit,
    onToggleCornerOverlay: (Boolean) -> Unit,
    onSetTheme: (ThemePreference) -> Unit,
    onStartGoogleOAuth: (String) -> Unit,
    onSyncNow: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestWakeCapture: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current

    var wakePhraseInput by remember(settings.wakePhrase) { mutableStateOf(settings.wakePhrase) }
    var apiKeyInput by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var modelInput by remember(settings.geminiModel) { mutableStateOf(settings.geminiModel) }
    var sttModelInput by remember(settings.geminiSttModel) { mutableStateOf(settings.geminiSttModel) }
    var openAiBaseInput by remember(settings.openAiSttBaseUrl) { mutableStateOf(settings.openAiSttBaseUrl) }
    var openAiKeyInput by remember(settings.openAiSttApiKey) { mutableStateOf(settings.openAiSttApiKey) }
    var openAiModelInput by remember(settings.openAiSttModel) { mutableStateOf(settings.openAiSttModel) }
    var clientIdInput by remember(settings.googleClientId) { mutableStateOf(settings.googleClientId) }
    var simulatedSpeech by remember { mutableStateOf("Hey Notepad take a 10 minute walk after lunch") }

    val wakePreview = remember(simulatedSpeech, wakePhraseInput) {
        WakePhraseMatcher.match(simulatedSpeech, wakePhraseInput)
    }

    val isGoogleConnected = settings.googleRefreshToken.isNotBlank() || settings.googleAccessToken.isNotBlank()
    val syncFormatter = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }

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
                text = "Capture, sync & theme",
                style = MaterialTheme.typography.headlineSmall,
                color = palette.ink,
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close setup", tint = palette.graphite)
            }
        }

        // Section 0: Theme switcher (Light / Dark / System)
        Text(
            text = "Appearance",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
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
                    Box(
                        modifier = Modifier.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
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

        // Section 1: Google Account Sync (OAuth 2.0 PKCE + Drive AppData)
        Text(
            text = "Google Account sync (macOS & Android)",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Syncs captures, timestamps, classification traces, rituals, and rewards via your Google Drive appDataFolder using OAuth 2.0 PKCE.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.graphite,
        )
        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            color = palette.canvas,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, palette.hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (isGoogleConnected) Icons.Rounded.CloudDone else Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = if (isGoogleConnected) palette.ritualTeal else palette.graphite,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = if (isGoogleConnected) {
                                settings.googleAccountEmail.ifBlank { "Connected Google Account" }
                            } else {
                                "Not signed in"
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = palette.ink,
                        )
                        val syncStamp = if (settings.lastCloudSyncEpochMs > 0L) {
                            "Last sync: ${syncFormatter.format(Instant.ofEpochMilli(settings.lastCloudSyncEpochMs).atZone(ZoneId.systemDefault()))}"
                        } else {
                            settings.lastSyncStatus
                        }
                        Text(
                            text = syncStamp,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.graphite,
                        )
                    }
                }

                OutlinedTextField(
                    value = clientIdInput,
                    onValueChange = {
                        clientIdInput = it
                        onUpdateSettings { s -> s.copy(googleClientId = it) }
                    },
                    label = { Text("Google OAuth Client ID (Installed / Android)") },
                    placeholder = { Text("123456-abc.apps.googleusercontent.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 2: Hands-free voice & earbuds
        Text(
            text = "Hands-free voice wake & earbuds",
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
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = voiceWakeState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (voiceWakeState.mode == VoiceWakeMode.LISTENING_FOR_WAKE ||
                        voiceWakeState.mode == VoiceWakeMode.CAPTURING_THOUGHT
                    ) {
                        palette.ritualTeal
                    } else {
                        palette.ink
                    },
                )
                Text(
                    text = "Audio route: ${voiceWakeState.activeAudioRoute} · Mic ${if (hasMicPermission) "granted" else "needed"} · Notifications ${if (hasNotificationPermission) "granted" else "needed"} · Bluetooth ${if (hasBluetoothPermission) "granted" else "needed"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.graphite,
                )
                if (!hasMicPermission || !hasNotificationPermission || !hasBluetoothPermission) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = onRequestCapturePermissions) {
                        Text("Grant voice & earbud permissions")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        ToggleSettingRow(
            title = "Always-ready wake-phrase listener",
            subtitle = "Runs a quiet foreground microphone service (supports earbud media button & lock-screen notification)",
            checked = settings.voiceWakeEnabled,
            onCheckedChange = onToggleVoiceWake,
        )
        ToggleSettingRow(
            title = "Cloud-first audio transcription (primary)",
            subtitle = "Saves raw WAV audio and transcribes via Gemini 3 / cloud API first; keeps Android SpeechRecognizer as fallback",
            checked = settings.cloudTranscriptionPrimary,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(cloudTranscriptionPrimary = enabled) } },
        )
        ToggleSettingRow(
            title = "Prefer connected earbuds (cloud-first primary)",
            subtitle = "Activates Bluetooth SCO / BLE or wired headset mic routing before recording raw audio",
            checked = settings.preferEarbudsMic && settings.cloudEarbudRoutingPrimary,
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(preferEarbudsMic = enabled, cloudEarbudRoutingPrimary = enabled) }
            },
        )
        ToggleSettingRow(
            title = "Auto-pause playing music during capture",
            subtitle = "Requests transient audio focus / media pause so music stops cleanly while speaking",
            checked = settings.pauseMusicOnCapture,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(pauseMusicOnCapture = enabled) } },
        )
        ToggleSettingRow(
            title = "Resume music after capture finishes",
            subtitle = "Releases audio focus cleanly when thought recording ends",
            checked = settings.autoResumeMusicAfterCapture,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoResumeMusicAfterCapture = enabled) } },
        )
        ToggleSettingRow(
            title = "Keep listening when screen is off",
            subtitle = "Holds a partial wake lock for pocket/walk capture",
            checked = settings.keepCpuAwakeForVoice,
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(keepCpuAwakeForVoice = enabled) } },
        )

        OutlinedTextField(
            value = wakePhraseInput,
            onValueChange = {
                wakePhraseInput = it
                onUpdateSettings { s -> s.copy(wakePhrase = it) }
            },
            label = { Text("Wake phrase") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = simulatedSpeech,
            onValueChange = { simulatedSpeech = it },
            label = { Text("Test wake-phrase parser") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (wakePreview.matched) {
                    "Wake matched! Note: \"${wakePreview.trailingThought.ifBlank { "(opens dictation)" }}\""
                } else {
                    "Wake phrase not detected yet"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (wakePreview.matched) palette.ritualTeal else palette.graphite,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                enabled = wakePreview.matched && wakePreview.trailingThought.isNotBlank(),
                onClick = { onTestWakeCapture(wakePreview.trailingThought) },
            ) {
                Text("Simulate capture")
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 3: Corner-pull gesture & lock screen
        Text(
            text = "Corner-pull pop-up & lock screen",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(6.dp))

        ToggleSettingRow(
            title = "Bottom-left corner pull",
            subtitle = "Pull inward toward screen center to pop up Quick Notepad",
            checked = settings.leftCornerTriggerEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(leftCornerTriggerEnabled = v) } },
        )
        ToggleSettingRow(
            title = "Bottom-right corner pull",
            subtitle = "Pull inward toward screen center to pop up Quick Notepad",
            checked = settings.rightCornerTriggerEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(rightCornerTriggerEnabled = v) } },
        )
        ToggleSettingRow(
            title = "System-wide corner overlay",
            subtitle = if (hasOverlayPermission) {
                "Show corner handles over other apps and unlocked screen"
            } else {
                "Requires Draw Over Other Apps permission in Android Settings"
            },
            checked = settings.cornerOverlayEnabled,
            onCheckedChange = { enabled ->
                if (enabled && !hasOverlayPermission) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    )
                    context.startActivity(intent)
                } else {
                    onToggleCornerOverlay(enabled)
                }
            },
        )

        Text(
            text = "Pull distance sensitivity: ${settings.cornerPullThresholdDp.toInt()} dp",
            style = MaterialTheme.typography.labelMedium,
            color = palette.graphite,
        )
        Slider(
            value = settings.cornerPullThresholdDp,
            onValueChange = { dp -> onUpdateSettings { it.copy(cornerPullThresholdDp = dp) } },
            valueRange = 36f..96f,
        )

        OutlinedButton(
            onClick = {
                context.startActivity(
                    QuickCaptureActivity.createIntent(
                        context,
                        source = CaptureSource.QUICK_TILE,
                        startVoiceImmediately = false,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text("Test lock-screen pop-up notepad window")
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(14.dp))

        // Section 4: Native AI (Gemini 3 Cloud Primary + Optional OpenAI-Compat STT)
        Text(
            text = "Gemini 3 AI & cloud speech transcription",
            style = MaterialTheme.typography.titleMedium,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Add your Google AI Studio API key to use Gemini 3 as the primary engine for cloud audio transcription, uploaded video/photo analysis, classification, and synthesis.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.graphite,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = {
                apiKeyInput = it
                onUpdateSettings { s -> s.copy(geminiApiKey = it) }
            },
            label = { Text("Gemini API key (stored locally)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = modelInput,
            onValueChange = {
                modelInput = it
                onUpdateSettings { s -> s.copy(geminiModel = it) }
            },
            label = { Text("Gemini 3 multimodal / chat model") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = sttModelInput,
            onValueChange = {
                sttModelInput = it
                onUpdateSettings { s -> s.copy(geminiSttModel = it) }
            },
            label = { Text("Gemini 3 cloud STT model (e.g., gemini-3.5-transcribe)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = openAiBaseInput,
            onValueChange = {
                openAiBaseInput = it
                onUpdateSettings { s -> s.copy(openAiSttBaseUrl = it) }
            },
            label = { Text("Optional OpenAI-compat STT base URL (Groq / OpenAI)") },
            placeholder = { Text("https://api.groq.com/openai/v1") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (openAiBaseInput.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = openAiKeyInput,
                onValueChange = {
                    openAiKeyInput = it
                    onUpdateSettings { s -> s.copy(openAiSttApiKey = it) }
                },
                label = { Text("OpenAI-compat STT API key") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = openAiModelInput,
                onValueChange = {
                    openAiModelInput = it
                    onUpdateSettings { s -> s.copy(openAiSttModel = it) }
                },
                label = { Text("OpenAI-compat STT model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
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
            .padding(vertical = 6.dp),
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
