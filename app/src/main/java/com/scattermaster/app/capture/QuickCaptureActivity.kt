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
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Stop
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
    REVIEW_5S,
    SAVING,
}

/**
 * Translucent Google Assistant-style pop-up notepad activity that renders over the home screen,
 * other apps, and the lock screen when lit (`setShowWhenLocked` + `setTurnScreenOn`).
 *
 * When launched via Floating Bubble, Assistant Swipe, or `"Hey Notepad"`, it captures live voice
 * until Stop / `"Stop Notepad"`, enters a 5-second editable review countdown (pausing immediately if
 * the user touches/edits), runs AI judgment with cross-referencing, saves transcript + `.wav`, and closes.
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
            initialSource == CaptureSource.EARBUD ||
            initialSource == CaptureSource.GESTURE_LEFT ||
            initialSource == CaptureSource.GESTURE_RIGHT

        setContent {
            ScatterMasterTheme {
                val settings by app.settingsStore.settings.collectAsState()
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
                                previewClassify = { text -> app.repository.previewClassification(text) },
                                onSave = { text, source, device, bucketOverride, wavPath, sttEngine ->
                                    scope.launch {
                                        val saved = app.repository.captureThought(
                                            rawText = text,
                                            source = source,
                                            audioDeviceName = device,
                                            bucketOverride = bucketOverride,
                                            audioFilePath = wavPath,
                                            transcriptionEngine = sttEngine,
                                        )
                                        Toast.makeText(
                                            this@QuickCaptureActivity,
                                            "Saved to ${saved.entry.bucket.displayName}",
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

    var stage by remember {
        mutableStateOf(if (!prefillText.isNullOrBlank()) OverlayStage.REVIEW_5S else OverlayStage.RECORDING)
    }
    var editedText by remember { mutableStateOf(prefillText.orEmpty()) }
    var activeSource by remember { mutableStateOf(source) }
    var activeDevice by remember { mutableStateOf<String?>(null) }
    var wavPath by remember { mutableStateOf<String?>(null) }
    var usedEngine by remember { mutableStateOf<String?>(if (!prefillText.isNullOrBlank()) "Wake Phrase + Prefill" else null) }

    var secondsRemaining by remember { mutableIntStateOf(5) }
    var progressFraction by remember { mutableFloatStateOf(1f) }
    var timerPausedByUser by remember { mutableStateOf(false) }

    val dictationHelper = remember {
        VoiceDictationHelper(context) { spoken, route, path, engine ->
            editedText = spoken
            activeDevice = route.deviceName
            if (route.isExternalHeadset && source == CaptureSource.VOICE_WAKE) {
                activeSource = CaptureSource.EARBUD
            }
            wavPath = path
            usedEngine = engine
            secondsRemaining = 5
            progressFraction = 1f
            timerPausedByUser = false
            stage = OverlayStage.REVIEW_5S
        }
    }
    val dictationState by dictationHelper.state.collectAsState()

    LaunchedEffect(hasMicPermission, stage) {
        if (prefillText.isNullOrBlank() && stage == OverlayStage.RECORDING && hasMicPermission && !dictationState.isListening && !dictationState.isTranscribing) {
            dictationHelper.startDictation(settings)
        }
    }

    LaunchedEffect(dictationState.isTranscribing) {
        if (dictationState.isTranscribing) {
            stage = OverlayStage.TRANSCRIBING
        }
    }

    // 5-second editable countdown: auto-saves & triggers AI cross-reference judgment if untouched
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
            if (stage == OverlayStage.REVIEW_5S && !timerPausedByUser) {
                val cleaned = editedText.trim()
                if (cleaned.isNotEmpty()) {
                    stage = OverlayStage.SAVING
                    onCommitSave(cleaned, activeSource, activeDevice, wavPath, usedEngine)
                } else {
                    wavPath?.let { File(it).delete() }
                    onDismiss()
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { dictationHelper.stopDictation(cancelOnly = true) }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = palette.sheet,
        border = BorderStroke(1.dp, palette.hairline),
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
                                    OverlayStage.TRANSCRIBING, OverlayStage.SAVING -> palette.indigo
                                    OverlayStage.REVIEW_5S -> palette.rewardBrass
                                },
                            ),
                    )
                    Text(
                        text = when (stage) {
                            OverlayStage.RECORDING -> "ScatterMaster Listening"
                            OverlayStage.TRANSCRIBING -> "Finalizing Transcript..."
                            OverlayStage.REVIEW_5S -> "Review Thought (${secondsRemaining}s)"
                            OverlayStage.SAVING -> "Running AI Judgment..."
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.ink,
                    )
                }
                IconButton(
                    onClick = {
                        dictationHelper.stopDictation(cancelOnly = true)
                        wavPath?.let { File(it).delete() }
                        onDismiss()
                    },
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Discard capture", tint = palette.graphite)
                }
            }

            if (!hasMicPermission && stage == OverlayStage.RECORDING) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = onRequestMicPermission,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Text(" Grant Microphone Permission")
                }
            } else if (stage == OverlayStage.RECORDING || stage == OverlayStage.TRANSCRIBING) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = palette.canvas,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (stage == OverlayStage.RECORDING) palette.ritualTeal else palette.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (dictationState.isExternalHeadset) Icons.Rounded.BluetoothAudio else Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = palette.ritualTeal,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${dictationState.activeDeviceName} · ${dictationState.engineLabel.ifBlank { source.displayName }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.graphite,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = dictationState.partialText.ifBlank {
                                if (stage == OverlayStage.TRANSCRIBING) {
                                    "Processing captured WAV audio..."
                                } else {
                                    "Speak freely — stops ONLY when you tap Stop or say \"Stop Notepad\""
                                }
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (dictationState.partialText.isBlank()) palette.graphite else palette.ink,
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
                        colors = ButtonDefaults.buttonColors(containerColor = palette.ritualTeal, contentColor = palette.sheet),
                        shape = RoundedCornerShape(12.dp),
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
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = palette.indigo, strokeWidth = 2.5.dp)
                    }
                }
            } else if (stage == OverlayStage.REVIEW_5S || stage == OverlayStage.SAVING) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (timerPausedByUser) {
                        "Timer paused while editing · Tap Save now when ready"
                    } else if (stage == OverlayStage.SAVING) {
                        "Cross-referencing notes & classifying..."
                    } else {
                        "Edit any inaccuracies or tap Save now · Auto-saves in ${secondsRemaining}s"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (timerPausedByUser) palette.indigo else palette.graphite,
                )
                if (!timerPausedByUser && stage == OverlayStage.REVIEW_5S) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = palette.rewardBrass,
                        trackColor = palette.inset,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.canvas, RoundedCornerShape(12.dp))
                        .border(1.dp, palette.hairline, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                ) {
                    if (editedText.isEmpty()) {
                        Text(
                            text = "No words recognized — type or tap DictateKeyboard to enter thought...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.graphite.copy(alpha = 0.7f),
                        )
                    }
                    BasicTextField(
                        value = editedText,
                        onValueChange = { next ->
                            editedText = next
                            timerPausedByUser = true
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.ink),
                        cursorBrush = SolidColor(palette.indigo),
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
                            wavPath?.let { File(it).delete() }
                            onDismiss()
                        },
                        enabled = stage != OverlayStage.SAVING,
                    ) {
                        Text("Discard", color = palette.crimsonNote)
                    }
                    if (!timerPausedByUser && stage == OverlayStage.REVIEW_5S) {
                        OutlinedButton(
                            onClick = { timerPausedByUser = true },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Edit")
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val clean = editedText.trim()
                            if (clean.isNotEmpty() && stage != OverlayStage.SAVING) {
                                stage = OverlayStage.SAVING
                                onCommitSave(clean, activeSource, activeDevice, wavPath, usedEngine)
                            }
                        },
                        enabled = editedText.trim().isNotEmpty() && stage != OverlayStage.SAVING,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo, contentColor = palette.sheet),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                        Text(" Save now")
                    }
                }
            }
        }
    }
}
