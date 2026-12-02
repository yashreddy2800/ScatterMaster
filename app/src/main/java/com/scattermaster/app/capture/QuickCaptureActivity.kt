package com.scattermaster.app.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.ui.components.QuickCaptureSheet
import com.scattermaster.app.ui.theme.ScatterColors
import com.scattermaster.app.ui.theme.ScatterMasterTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private enum class OverlayStage {
    RECORDING,
    TRANSCRIBING,
    REWORDING,
    REVIEW_5S,
    SAVING,
}

/**
 * Translucent Google Assistant-style pop-up notepad activity rendering over the home screen,
 * other apps, and lock screen when lit (`setShowWhenLocked` + `setTurnScreenOn`).
 *
 * Pipeline:
 * 1. Continuous recording until user taps Stop or says `"Stop Notepad"`.
 * 2. Local / Cloud STT transcription.
 * 3. Optional AI Auto-Rewording (`Rewording Enabled`) fixing punctuation, spelling, and context errors.
 * 4. Editable 5-second countdown (with one-tap `"Use raw"` revert chip & pause on touch) before AI save.
 * 5. Zero lost recordings: closing/backing out mid-recording saves `.wav` & runs background Cloud API STT.
 */
class QuickCaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        enableEdgeToEdge()

        val app = application as ScatterMasterApp
        val initialSource = intent.getStringExtra(EXTRA_SOURCE)
            ?.let { runCatching { CaptureSource.valueOf(it) }.getOrNull() }
            ?: CaptureSource.MANUAL
        val startVoice = intent.getBooleanExtra(EXTRA_START_VOICE, false)
        val prefillText = intent.getStringExtra(EXTRA_PREFILL_TEXT)

        val assistantVoiceMode = startVoice ||
            !prefillText.isNullOrBlank() ||
            initialSource == CaptureSource.FLOATING_BUBBLE ||
            initialSource == CaptureSource.ASSISTANT_SWIPE ||
            initialSource == CaptureSource.VOICE_WAKE ||
            initialSource == CaptureSource.EARBUD

        setContent {
            val settings by app.settingsStore.settings.collectAsState()
            ScatterMasterTheme(
                themePreference = settings.themePreference,
                designPreset = settings.designPreset,
            ) {
                val scope = rememberCoroutineScope()
                var hasMic by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                val micLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    hasMic = granted
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() },
                        ),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    ) {
                        if (assistantVoiceMode) {
                            AssistantVoiceOverlaySheet(
                                app = app,
                                source = initialSource,
                                settings = settings,
                                prefillText = prefillText,
                                hasMicPermission = hasMic,
                                onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onCommitSave = { editedText, resolvedSource, device, wavPath, sttEngine ->
                                    scope.launch {
                                        val saved = app.repository.captureThought(
                                            rawText = editedText,
                                            source = resolvedSource,
                                            audioDeviceName = device,
                                            bucketOverride = null,
                                            audioFilePath = wavPath,
                                            transcriptionEngine = sttEngine,
                                        )
                                        Toast.makeText(
                                            this@QuickCaptureActivity,
                                            "AI classified -> ${saved.entry.bucket.displayName}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        finish()
                                    }
                                },
                                onDismiss = { finish() },
                            )
                        } else {
                            QuickCaptureSheet(
                                initialSource = initialSource,
                                appSettings = settings,
                                startVoiceImmediately = false,
                                hasMicPermission = hasMic,
                                onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onSave = { text, source, device, wavPath, sttEngine ->
                                    scope.launch {
                                        val saved = app.repository.captureThought(
                                            rawText = text,
                                            source = source,
                                            audioDeviceName = device,
                                            bucketOverride = null,
                                            audioFilePath = wavPath,
                                            transcriptionEngine = sttEngine,
                                        )
                                        Toast.makeText(
                                            this@QuickCaptureActivity,
                                            "AI classified -> ${saved.entry.bucket.displayName}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        finish()
                                    }
                                },
                                onDismiss = { finish() },
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_SOURCE = "extra_source"
        private const val EXTRA_START_VOICE = "extra_start_voice"
        private const val EXTRA_PREFILL_TEXT = "extra_prefill_text"

        fun createIntent(
            context: Context,
            source: CaptureSource,
            startVoiceImmediately: Boolean,
            prefillText: String? = null,
        ): Intent = Intent(context, QuickCaptureActivity::class.java).apply {
            putExtra(EXTRA_SOURCE, source.name)
            putExtra(EXTRA_START_VOICE, startVoiceImmediately)
            if (!prefillText.isNullOrBlank()) {
                putExtra(EXTRA_PREFILL_TEXT, prefillText)
            }
        }
    }
}

@Composable
private fun AssistantVoiceOverlaySheet(
    app: ScatterMasterApp,
    source: CaptureSource,
    settings: AppSettings,
    prefillText: String?,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onCommitSave: (
        text: String,
        source: CaptureSource,
        audioDevice: String?,
        audioFilePath: String?,
        transcriptionEngine: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var stage by remember {
        mutableStateOf(if (!prefillText.isNullOrBlank()) OverlayStage.REVIEW_5S else OverlayStage.RECORDING)
    }
    var editedText by remember { mutableStateOf(prefillText.orEmpty()) }
    var rawTranscriptText by remember { mutableStateOf(prefillText.orEmpty()) }
    var wasReworded by remember { mutableStateOf(false) }
    var activeSource by remember { mutableStateOf(source) }
    var activeDevice by remember { mutableStateOf<String?>(null) }
    var wavPath by remember { mutableStateOf<String?>(null) }
    var usedEngine by remember { mutableStateOf<String?>(if (!prefillText.isNullOrBlank()) "Wake Phrase + Prefill" else null) }
    var explicitlyDiscarded by remember { mutableStateOf(false) }
    var committedSave by remember { mutableStateOf(false) }

    var secondsRemaining by remember { mutableIntStateOf(5) }
    var progressFraction by remember { mutableFloatStateOf(1f) }
    var timerPausedByUser by remember { mutableStateOf(false) }

    val dictationHelper = remember {
        VoiceDictationHelper(context) { spoken, route, path, engine ->
            rawTranscriptText = spoken
            activeDevice = route.deviceName
            if (route.isExternalHeadset && source == CaptureSource.VOICE_WAKE) {
                activeSource = CaptureSource.EARBUD
            }
            wavPath = path
            usedEngine = engine

            if (settings.rewordingEnabled && spoken.trim().length >= 4) {
                stage = OverlayStage.REWORDING
                scope.launch {
                    val result = app.rewordingEngine.polish(context, spoken, settings)
                    editedText = result.polishedText
                    wasReworded = result.wasReworded
                    secondsRemaining = 5
                    progressFraction = 1f
                    timerPausedByUser = false
                    stage = OverlayStage.REVIEW_5S
                }
            } else {
                editedText = spoken
                wasReworded = false
                secondsRemaining = 5
                progressFraction = 1f
                timerPausedByUser = false
                stage = OverlayStage.REVIEW_5S
            }
        }
    }
    val dictationState by dictationHelper.state.collectAsState()

    fun preserveActiveRecordingAndExit() {
        if (explicitlyDiscarded || committedSave) {
            onDismiss()
            return
        }
        val preserved = dictationHelper.stopAndPreserveWavForBackground()
        val activeWav = preserved?.wavFile ?: wavPath?.let(::File)?.takeIf { it.exists() && it.length() > 16_000L }
        if (activeWav != null) {
            app.submitBackgroundCloudAudioCapture(
                wavFile = activeWav,
                source = activeSource,
                audioDeviceName = preserved?.route?.deviceName ?: activeDevice,
                partialFallbackText = preserved?.partialFallback ?: editedText,
            )
            Toast.makeText(
                context,
                "Audio saved — running Cloud transcription & AI classification in background",
                Toast.LENGTH_SHORT,
            ).show()
        } else if (preserved != null && preserved.partialFallback.isNotBlank()) {
            onCommitSave(
                preserved.partialFallback,
                activeSource,
                preserved.route.deviceName,
                null,
                "Saved Partial on Exit",
            )
            committedSave = true
            return
        }
        onDismiss()
    }

    LaunchedEffect(hasMicPermission, stage) {
        if (prefillText.isNullOrBlank() &&
            stage == OverlayStage.RECORDING &&
            hasMicPermission &&
            !dictationState.isListening &&
            !dictationState.isTranscribing
        ) {
            dictationHelper.startDictation(settings)
        }
    }

    LaunchedEffect(dictationState.isTranscribing) {
        if (dictationState.isTranscribing && stage == OverlayStage.RECORDING) {
            stage = OverlayStage.TRANSCRIBING
        }
    }

    LaunchedEffect(stage, timerPausedByUser) {
        if (stage == OverlayStage.REVIEW_5S && !timerPausedByUser) {
            val totalMs = 5000L
            val stepMs = 100L
            var elapsed = 0L
            while (elapsed < totalMs && stage == OverlayStage.REVIEW_5S && !timerPausedByUser) {
                delay(stepMs)
                elapsed += stepMs
                val leftMs = (totalMs - elapsed).coerceAtLeast(0L)
                secondsRemaining = ((leftMs + 999L) / 1000L).toInt()
                progressFraction = leftMs.toFloat() / totalMs.toFloat()
            }
            if (stage == OverlayStage.REVIEW_5S && !timerPausedByUser && !committedSave) {
                val cleaned = editedText.trim()
                if (cleaned.isNotEmpty()) {
                    committedSave = true
                    stage = OverlayStage.SAVING
                    onCommitSave(cleaned, activeSource, activeDevice, wavPath, usedEngine)
                } else {
                    wavPath?.let { File(it).delete() }
                    explicitlyDiscarded = true
                    onDismiss()
                }
            }
        }
    }

    // Zero-loss safeguard when Android activity is dismissed externally (Back, scrim tap, swipe away)
    DisposableEffect(Unit) {
        onDispose {
            if (!explicitlyDiscarded && !committedSave) {
                val preserved = dictationHelper.stopAndPreserveWavForBackground()
                val file = preserved?.wavFile ?: wavPath?.let(::File)?.takeIf { it.exists() && it.length() > 16_000L }
                if (file != null) {
                    app.submitBackgroundCloudAudioCapture(
                        wavFile = file,
                        source = activeSource,
                        audioDeviceName = preserved?.route?.deviceName ?: activeDevice,
                        partialFallbackText = preserved?.partialFallback ?: editedText,
                    )
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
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
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                when (stage) {
                                    OverlayStage.RECORDING -> palette.ritualTeal
                                    OverlayStage.TRANSCRIBING, OverlayStage.REWORDING, OverlayStage.SAVING -> palette.indigo
                                    OverlayStage.REVIEW_5S -> palette.rewardBrass
                                },
                            ),
                    )
                    Text(
                        text = when (stage) {
                            OverlayStage.RECORDING -> "ScatterMaster Listening"
                            OverlayStage.TRANSCRIBING -> "Transcribing Captured WAV..."
                            OverlayStage.REWORDING -> "Polishing Transcript..."
                            OverlayStage.REVIEW_5S -> "Review Thought (${secondsRemaining}s)"
                            OverlayStage.SAVING -> "Cross-Referencing & Classifying..."
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(onClick = { preserveActiveRecordingAndExit() }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close overlay (preserves audio)", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (!hasMicPermission && stage == OverlayStage.RECORDING) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onRequestMicPermission,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Text(" Grant Microphone Permission")
                }
            } else if (stage == OverlayStage.RECORDING || stage == OverlayStage.TRANSCRIBING || stage == OverlayStage.REWORDING) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = when {
                                    stage == OverlayStage.REWORDING -> Icons.Rounded.AutoFixHigh
                                    dictationState.isExternalHeadset -> Icons.Rounded.BluetoothAudio
                                    else -> Icons.Rounded.GraphicEq
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${dictationState.activeDeviceName} · ${dictationState.engineLabel.ifBlank { source.displayName }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = when (stage) {
                                OverlayStage.REWORDING -> "Fixing punctuation, spelling & context errors..."
                                OverlayStage.TRANSCRIBING -> "Transcribing captured audio..."
                                else -> dictationState.partialText.ifBlank {
                                    "Speak freely — stops ONLY when you tap Stop or say \"Stop Notepad\""
                                }
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                if (stage == OverlayStage.RECORDING) {
                    Button(
                        onClick = {
                            stage = OverlayStage.TRANSCRIBING
                            dictationHelper.stopAndTranscribe()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Text("  Stop & Review")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                    }
                }
            } else if (stage == OverlayStage.REVIEW_5S || stage == OverlayStage.SAVING) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (timerPausedByUser) {
                            "Paused while editing · Tap Save when ready"
                        } else if (stage == OverlayStage.SAVING) {
                            "Cross-referencing notes & classifying..."
                        } else {
                            "Auto-saves & AI classifies in ${secondsRemaining}s"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (wasReworded && rawTranscriptText.isNotBlank() && stage == OverlayStage.REVIEW_5S) {
                        AssistChip(
                            onClick = {
                                editedText = rawTranscriptText
                                wasReworded = false
                                timerPausedByUser = true
                            },
                            label = { Text("Use raw", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        )
                    }
                }
                if (!timerPausedByUser && stage == OverlayStage.REVIEW_5S) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    if (editedText.isEmpty()) {
                        Text(
                            text = "No words recognized — type or tap DictateKeyboard to enter thought...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    BasicTextField(
                        value = editedText,
                        onValueChange = { next ->
                            editedText = next
                            timerPausedByUser = true
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp),
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            explicitlyDiscarded = true
                            wavPath?.let { File(it).delete() }
                            onDismiss()
                        },
                        enabled = stage != OverlayStage.SAVING,
                    ) {
                        Text("Discard", color = MaterialTheme.colorScheme.error)
                    }
                    if (!timerPausedByUser && stage == OverlayStage.REVIEW_5S) {
                        OutlinedButton(
                            onClick = { timerPausedByUser = true },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Edit")
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val clean = editedText.trim()
                            if (clean.isNotEmpty() && stage != OverlayStage.SAVING && !committedSave) {
                                committedSave = true
                                stage = OverlayStage.SAVING
                                onCommitSave(clean, activeSource, activeDevice, wavPath, usedEngine)
                            }
                        },
                        enabled = editedText.trim().isNotEmpty() && stage != OverlayStage.SAVING,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                        Text(" Save now")
                    }
                }
            }
        }
    }
}
