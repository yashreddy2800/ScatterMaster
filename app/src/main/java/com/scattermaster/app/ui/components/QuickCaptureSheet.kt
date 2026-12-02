package com.scattermaster.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.capture.VoiceDictationHelper
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.ingest.StructuredPhysicalNoteParser
import com.scattermaster.app.ui.theme.MdSpacing
import com.scattermaster.app.ui.theme.ScatterColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Distraction-free Quick Notepad sheet:
 * - Zero manual bucket selector (`Daily Ritual` vs. `Milestone Reward` is always judged automatically by Engine 2 AI).
 * - Preserves DictateKeyboard voice button ownership during manual typing.
 */
@Composable
fun QuickCaptureSheet(
    initialSource: CaptureSource,
    appSettings: AppSettings,
    startVoiceImmediately: Boolean,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onSave: (
        text: String,
        source: CaptureSource,
        audioDevice: String?,
        audioFilePath: String?,
        transcriptionEngine: String?,
        rewordPending: Boolean,
        rawUnrewordedText: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = ScatterColors.tokens
    val context = LocalContext.current
    val app = context.applicationContext as? ScatterMasterApp
    val scope = rememberCoroutineScope()

    var noteText by remember { mutableStateOf("") }
    var activeSource by remember(initialSource) { mutableStateOf(initialSource) }
    var activeAudioDevice by remember { mutableStateOf<String?>(null) }
    var savedAudioFilePath by remember { mutableStateOf<String?>(null) }
    var usedSttEngine by remember { mutableStateOf<String?>(null) }
    var isPolishingVoice by remember { mutableStateOf(false) }
    var rewordPendingOnSave by remember { mutableStateOf(false) }
    var rawTranscriptText by remember { mutableStateOf<String?>(null) }
    var activeRewordJob by remember { mutableStateOf<Job?>(null) }

    val dictationHelper = remember {
        VoiceDictationHelper(context) { spoken, route, wavPath, engine ->
            activeAudioDevice = route.deviceName
            activeSource = if (route.isExternalHeadset) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
            if (wavPath != null) savedAudioFilePath = wavPath
            usedSttEngine = engine

            if (app != null && appSettings.rewordingEnabled && spoken.trim().length >= 4) {
                isPolishingVoice = true
                activeRewordJob?.cancel()
                activeRewordJob = scope.launch {
                    val res = app.rewordingEngine.polish(context, spoken, appSettings)
                    noteText = if (noteText.isBlank()) res.polishedText else "${noteText.trimEnd()} ${res.polishedText}"
                    rewordPendingOnSave = !res.rewordSucceeded
                    rawTranscriptText = if (!res.rewordSucceeded) spoken else null
                    isPolishingVoice = false
                }
            } else {
                noteText = if (noteText.isBlank()) spoken else "${noteText.trimEnd()} $spoken"
                rewordPendingOnSave = false
                rawTranscriptText = null
            }
        }
    }
    val dictationState by dictationHelper.state.collectAsState()

    LaunchedEffect(appSettings.preferEarbudsMic) {
        dictationHelper.refreshAudioRoute(appSettings.preferEarbudsMic)
    }

    LaunchedEffect(startVoiceImmediately, hasMicPermission) {
        if (startVoiceImmediately && hasMicPermission) {
            dictationHelper.startDictation(appSettings)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeRewordJob?.cancel()
            dictationHelper.stopDictation(cancelOnly = true)
        }
    }

    val clockLabel = remember { LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) }
    val focusRequester = remember { FocusRequester() }
    val showEmbeddedVoiceBar = startVoiceImmediately || initialSource != CaptureSource.MANUAL

    LaunchedEffect(showEmbeddedVoiceBar) {
        if (!showEmbeddedVoiceBar) {
            focusRequester.requestFocus()
        }
    }

    val hasCloudKey = appSettings.effectiveTranscriptionKeys().isNotEmpty()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                ) {
                    Text(
                        text = "Quick notepad",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "$clockLabel · ${activeSource.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close quick notepad",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (showEmbeddedVoiceBar) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = if (dictationState.isListening) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!hasMicPermission) {
                                    onRequestMicPermission()
                                } else if (dictationState.isListening) {
                                    dictationHelper.stopAndTranscribe()
                                } else if (!dictationState.isTranscribing) {
                                    dictationHelper.startDictation(appSettings)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (dictationState.isListening) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (dictationState.isTranscribing || isPolishingVoice) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Icon(
                                        imageVector = when {
                                            dictationState.isListening -> Icons.Rounded.Stop
                                            dictationState.isExternalHeadset -> Icons.Rounded.BluetoothAudio
                                            else -> Icons.Rounded.Mic
                                        },
                                        contentDescription = "Toggle voice capture",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = when {
                                        !hasMicPermission -> "Enable microphone to record thoughts"
                                        isPolishingVoice -> "Polishing transcript..."
                                        dictationState.isTranscribing -> "Transcribing saved WAV..."
                                        dictationState.isListening -> "Recording raw WAV via ${dictationState.activeDeviceName}"
                                        else -> "Tap to speak via ${dictationState.activeDeviceName}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val sub = when {
                                    dictationState.partialText.isNotBlank() -> dictationState.partialText
                                    dictationState.errorMessage != null -> dictationState.errorMessage!!
                                    appSettings.transcriptionVerified ->
                                        "${appSettings.transcriptionDetectedProvider.displayName} · ${appSettings.transcriptionDetectedModel}"
                                    hasCloudKey -> "Cloud STT key configured"
                                    else -> "Configure Local Model or Cloud STT key in Setup"
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (dictationState.errorMessage != null) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        if (dictationState.isListening) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Just write or dictate — AI automatically classifies & cross-references notes.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (savedAudioFilePath != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Raw WAV saved (${usedSttEngine ?: "Recorded"})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            val detectedBatch = remember(noteText) { StructuredPhysicalNoteParser.parseIfStructured(noteText) }
            if (detectedBatch != null) {
                val dateCount = detectedBatch.map { it.localDate }.distinct().size
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Physical note · ${detectedBatch.size} thoughts across $dateCount date(s) (time unclassified)",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 240.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(tokens.cardRadius - 4.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(tokens.cardRadius - 4.dp))
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (noteText.isEmpty()) {
                    Text(
                        text = "Jot any thought, habit cue, or reward idea...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                BasicTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 152.dp)
                        .focusRequester(focusRequester),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Discard")
                }
                Spacer(modifier = Modifier.width(MdSpacing.sm))
                Button(
                    onClick = {
                        if (noteText.trim().isNotEmpty()) {
                            onSave(
                                noteText.trim(),
                                activeSource,
                                activeAudioDevice,
                                savedAudioFilePath,
                                usedSttEngine,
                                rewordPendingOnSave,
                                rawTranscriptText,
                            )
                        }
                    },
                    enabled = noteText.trim().isNotEmpty() && !dictationState.isTranscribing && !isPolishingVoice,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Save & Classify", maxLines = 1)
                }
            }
        }
    }
}
