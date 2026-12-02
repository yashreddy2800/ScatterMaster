package com.scattermaster.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.scattermaster.app.ai.ClassificationOutcome
import com.scattermaster.app.capture.VoiceDictationHelper
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.ui.theme.ScatterColors
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickCaptureSheet(
    initialSource: CaptureSource,
    appSettings: AppSettings,
    startVoiceImmediately: Boolean,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    previewClassify: (String) -> ClassificationOutcome,
    onSave: (
        text: String,
        source: CaptureSource,
        audioDevice: String?,
        bucketOverride: BucketType?,
        audioFilePath: String?,
        transcriptionEngine: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current

    var noteText by remember { mutableStateOf("") }
    var activeSource by remember(initialSource) { mutableStateOf(initialSource) }
    var activeAudioDevice by remember { mutableStateOf<String?>(null) }
    var savedAudioFilePath by remember { mutableStateOf<String?>(null) }
    var usedSttEngine by remember { mutableStateOf<String?>(null) }
    var manualBucket by remember { mutableStateOf<BucketType?>(null) }
    var showPreviewTrace by remember { mutableStateOf(true) }

    val dictationHelper = remember {
        VoiceDictationHelper(context) { spoken, route, wavPath, engine ->
            noteText = if (noteText.isBlank()) spoken else "${noteText.trimEnd()} $spoken"
            activeAudioDevice = route.deviceName
            activeSource = if (route.isExternalHeadset) CaptureSource.EARBUD else CaptureSource.VOICE_WAKE
            if (wavPath != null) savedAudioFilePath = wavPath
            usedSttEngine = engine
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
        onDispose { dictationHelper.stopDictation(cancelOnly = true) }
    }

    val preview = remember(noteText) {
        if (noteText.trim().length >= 3) previewClassify(noteText) else null
    }
    val effectiveBucket = manualBucket ?: preview?.bucket ?: BucketType.DAILY_RITUAL
    val clockLabel = remember { LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) }
    val focusRequester = remember { FocusRequester() }
    val showEmbeddedVoiceBar = startVoiceImmediately || initialSource != CaptureSource.MANUAL

    LaunchedEffect(showEmbeddedVoiceBar) {
        if (!showEmbeddedVoiceBar) {
            focusRequester.requestFocus()
        }
    }

    val hasCloudKey = appSettings.transcriptionApiKey.isNotBlank()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .imePadding(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = palette.sheet,
        border = BorderStroke(1.dp, palette.hairline),
        tonalElevation = 0.dp,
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Quick notepad",
                        style = MaterialTheme.typography.headlineSmall,
                        color = palette.ink,
                    )
                    Surface(
                        color = palette.inset,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "$clockLabel  ${activeSource.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.graphite,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close quick notepad",
                        tint = palette.graphite,
                    )
                }
            }

            if (showEmbeddedVoiceBar) {
                Spacer(modifier = Modifier.height(10.dp))

                // Cloud or Local Sherpa-ONNX Voice capture bar (hidden inside normal manual notepad so DictateKeyboard owns mic input cleanly)
                Surface(
                    color = if (dictationState.isListening) palette.ritualTint else palette.canvas,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (dictationState.isListening) palette.ritualTeal else palette.hairline,
                    ),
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
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (dictationState.isListening) palette.ritualTeal else palette.indigo,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (dictationState.isTranscribing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = palette.sheet,
                                    )
                                } else {
                                    Icon(
                                        imageVector = when {
                                            dictationState.isListening -> Icons.Rounded.Stop
                                            dictationState.isExternalHeadset -> Icons.Rounded.BluetoothAudio
                                            else -> Icons.Rounded.Mic
                                        },
                                        contentDescription = "Toggle voice capture",
                                        tint = palette.sheet,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = when {
                                        !hasMicPermission -> "Enable microphone to record thoughts"
                                        dictationState.isTranscribing -> "Transcribing saved WAV..."
                                        dictationState.isListening -> "Recording raw WAV via ${dictationState.activeDeviceName}"
                                        else -> "Tap to speak via ${dictationState.activeDeviceName}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = palette.ink,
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
                                    color = if (dictationState.errorMessage != null) palette.crimsonNote else palette.graphite,
                                )
                            }
                        }
                        if (dictationState.isListening) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = palette.ritualTeal,
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Focused for typing or DictateKeyboard floating voice button.",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.graphite,
                )
            }

            if (savedAudioFilePath != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Raw WAV audio saved (${usedSttEngine ?: "Recorded"})",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.ritualTeal,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.canvas, RoundedCornerShape(12.dp))
                    .border(1.dp, palette.hairline, RoundedCornerShape(12.dp))
                    .padding(14.dp),
            ) {
                if (noteText.isEmpty()) {
                    Text(
                        text = "Jot a fleeting thought, 1% daily habit, or milestone reward...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.graphite.copy(alpha = 0.72f),
                    )
                }
                BasicTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.ink),
                    cursorBrush = SolidColor(palette.indigo),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .focusRequester(focusRequester),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BucketChip(
                    label = "Daily Ritual",
                    selected = effectiveBucket == BucketType.DAILY_RITUAL,
                    accent = palette.ritualTeal,
                    tint = palette.ritualTint,
                    onClick = { manualBucket = BucketType.DAILY_RITUAL },
                    modifier = Modifier.weight(1f),
                )
                BucketChip(
                    label = "Milestone Reward",
                    selected = effectiveBucket == BucketType.MILESTONE_REWARD,
                    accent = palette.rewardBrass,
                    tint = palette.rewardTint,
                    onClick = { manualBucket = BucketType.MILESTONE_REWARD },
                    modifier = Modifier.weight(1f),
                )
            }

            if (preview != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = palette.inset.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showPreviewTrace = !showPreviewTrace },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (manualBucket != null && manualBucket != preview.bucket) {
                                    "Manual override (AI suggested ${preview.bucket.displayName})"
                                } else {
                                    "Why ${preview.bucket.displayName} (${(preview.confidence * 100).toInt()}%)"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.ink,
                            )
                            Icon(
                                imageVector = if (showPreviewTrace) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle trace preview",
                                tint = palette.graphite,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        AnimatedVisibility(visible = showPreviewTrace) {
                            Column(modifier = Modifier.padding(top = 6.dp)) {
                                Text(
                                    text = preview.reasoningSummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.graphite,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    preview.matchedSignals.forEach { signal ->
                                        Surface(
                                            color = palette.sheet,
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, palette.hairline),
                                        ) {
                                            Text(
                                                text = signal,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.ink,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = palette.hairline)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Discard", color = palette.graphite)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        if (noteText.trim().isNotEmpty()) {
                            onSave(
                                noteText.trim(),
                                activeSource,
                                activeAudioDevice,
                                manualBucket,
                                savedAudioFilePath,
                                usedSttEngine,
                            )
                        }
                    },
                    enabled = noteText.trim().isNotEmpty() && !dictationState.isTranscribing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.indigo,
                        contentColor = palette.sheet,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Save thought")
                }
            }
        }
    }
}

@Composable
private fun BucketChip(
    label: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = ScatterColors.palette
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = if (selected) tint else palette.canvas,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) accent else palette.hairline),
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) accent else palette.graphite,
            )
        }
    }
}
