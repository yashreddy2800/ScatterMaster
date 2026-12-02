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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.scattermaster.app.ScatterMasterApp
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.sync.RewordRetryWorker
import com.scattermaster.app.ui.components.QuickCaptureSheet
import com.scattermaster.app.ui.theme.ScatterMasterTheme
import kotlinx.coroutines.Job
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
 * 1. Continuous recording until user taps Stop or says `"Stop Notepad"` (with start/stop haptics).
 * 2. Local / Cloud STT transcription with multi-key failover.
 * 3. Optional AI Auto-Rewording with `"Cancel Reword & Save Raw"` escape hatch + WorkManager retry.
 * 4. Optional 5s auto-save in Hands-Free mode only (with `"Cancel Auto-Save"` + Discard).
 * 5. Cancelling or dismissing discards uncommitted audio cleanly without saving background stubs.
 */
class QuickCaptureActivity : ComponentActivity() {

    override fun onDestroy() {
        super.onDestroy()
        if (!isChangingConfigurations) {
            VoiceWakeService.resumeIfArmed(this)
        }
    }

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
        val startCueAlreadyPlayed = intent.getBooleanExtra(EXTRA_START_CUE_ALREADY_PLAYED, false)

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

                var showAssistantEdgeGlow by remember {
                    mutableStateOf(assistantVoiceMode && prefillText.isNullOrBlank())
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
                    AssistantEdgeGlowOverlay(visible = showAssistantEdgeGlow)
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
                                startCueAlreadyPlayed = startCueAlreadyPlayed,
                                hasMicPermission = hasMic,
                                onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                onRecordingStateChanged = { isRecording ->
                                    showAssistantEdgeGlow = isRecording
                                },
                                onCommitSave = { editedText, resolvedSource, device, wavPath, sttEngine, rewordPending, rawUnreworded ->
                                    scope.launch {
                                        val saved = app.repository.captureThought(
                                            rawText = editedText,
                                            source = resolvedSource,
                                            audioDeviceName = device,
                                            bucketOverride = null,
                                            audioFilePath = wavPath,
                                            transcriptionEngine = sttEngine,
                                            rewordPending = rewordPending,
                                            rawUnrewordedText = rawUnreworded,
                                        )
                                        if (rewordPending) {
                                            RewordRetryWorker.enqueue(this@QuickCaptureActivity)
                                        }
                                        Toast.makeText(
                                            this@QuickCaptureActivity,
                                            if (rewordPending) {
                                                "Saved raw (${saved.entry.bucket.displayName}) · AI polish queued"
                                            } else {
                                                "Saved to ${saved.entry.bucket.displayName}"
                                            },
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
                                onSave = { text, source, device, wavPath, sttEngine, rewordPending, rawUnreworded ->
                                    scope.launch {
                                        val saved = app.repository.captureThought(
                                            rawText = text,
                                            source = source,
                                            audioDeviceName = device,
                                            bucketOverride = null,
                                            audioFilePath = wavPath,
                                            transcriptionEngine = sttEngine,
                                            rewordPending = rewordPending,
                                            rawUnrewordedText = rawUnreworded,
                                        )
                                        if (rewordPending) {
                                            RewordRetryWorker.enqueue(this@QuickCaptureActivity)
                                        }
                                        Toast.makeText(
                                            this@QuickCaptureActivity,
                                            if (rewordPending) {
                                                "Saved raw (${saved.entry.bucket.displayName}) · AI polish queued"
                                            } else {
                                                "Saved to ${saved.entry.bucket.displayName}"
                                            },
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
        private const val EXTRA_START_CUE_ALREADY_PLAYED = "extra_start_cue_played"

        fun createIntent(
            context: Context,
            source: CaptureSource,
            startVoiceImmediately: Boolean,
            prefillText: String? = null,
            startCueAlreadyPlayed: Boolean = false,
        ): Intent = Intent(context, QuickCaptureActivity::class.java).apply {
            putExtra(EXTRA_SOURCE, source.name)
            putExtra(EXTRA_START_VOICE, startVoiceImmediately)
            putExtra(EXTRA_START_CUE_ALREADY_PLAYED, startCueAlreadyPlayed)
            if (!prefillText.isNullOrBlank()) {
                putExtra(EXTRA_PREFILL_TEXT, prefillText)
            }
        }
    }
}

@Composable
private fun AssistantEdgeGlowOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(260)),
        modifier = Modifier.fillMaxSize(),
    ) {
        val transition = rememberInfiniteTransition(label = "assistant_edge_sweep")
        val sweepAngle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sweep_angle",
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val corner = CornerRadius(30.dp.toPx(), 30.dp.toPx())
            val matrix = android.graphics.Matrix().apply {
                setRotate(sweepAngle, size.width / 2f, size.height / 2f)
            }
            val shader = android.graphics.SweepGradient(
                size.width / 2f,
                size.height / 2f,
                intArrayOf(
                    android.graphics.Color.WHITE,
                    0xFF93C5FD.toInt(),
                    0xFF38BDF8.toInt(),
                    0xFF34D399.toInt(),
                    android.graphics.Color.WHITE,
                    0xFFC4B5FD.toInt(),
                    android.graphics.Color.WHITE,
                ),
                null,
            ).apply { setLocalMatrix(matrix) }
            val brush = ShaderBrush(shader)
            // Soft outer feathered Assistant aura anchored cleanly to screen perimeter
            drawRoundRect(
                brush = brush,
                cornerRadius = corner,
                style = Stroke(width = 18.dp.toPx()),
                alpha = 0.24f,
            )
            // Medium luminance halo
            drawRoundRect(
                brush = brush,
                cornerRadius = corner,
                style = Stroke(width = 7.dp.toPx()),
                alpha = 0.56f,
            )
            // Crisp inner white-prismatic edge border
            drawRoundRect(
                brush = brush,
                cornerRadius = corner,
                style = Stroke(width = 2.6.dp.toPx()),
                alpha = 0.95f,
            )
            // Crisp white rim anchoring all 4 display edges
            drawRoundRect(
                color = Color.White.copy(alpha = 0.58f),
                cornerRadius = corner,
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }
    }
}

@Composable
private fun AssistantVoiceOverlaySheet(
    app: ScatterMasterApp,
    source: CaptureSource,
    settings: AppSettings,
    prefillText: String?,
    startCueAlreadyPlayed: Boolean,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onRecordingStateChanged: (Boolean) -> Unit = {},
    onCommitSave: (
        text: String,
        source: CaptureSource,
        audioDevice: String?,
        audioFilePath: String?,
        transcriptionEngine: String?,
        rewordPending: Boolean,
        rawUnrewordedText: String?,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var stage by remember {
        mutableStateOf(if (!prefillText.isNullOrBlank()) OverlayStage.REVIEW_5S else OverlayStage.RECORDING)
    }
    var editedText by remember { mutableStateOf(prefillText.orEmpty()) }
    var rawTranscriptText by remember { mutableStateOf(prefillText.orEmpty()) }
    var wasReworded by remember { mutableStateOf(false) }
    var rewordPendingOnSave by remember { mutableStateOf(false) }
    var activeRewordJob by remember { mutableStateOf<Job?>(null) }

    var activeSource by remember { mutableStateOf(source) }
    var activeDevice by remember { mutableStateOf<String?>(null) }
    var wavPath by remember { mutableStateOf<String?>(null) }
    var usedEngine by remember { mutableStateOf<String?>(if (!prefillText.isNullOrBlank()) "Wake Phrase + Prefill" else null) }
    var explicitlyDiscarded by remember { mutableStateOf(false) }
    var committedSave by remember { mutableStateOf(false) }

    val isHandsFreeSource = activeSource == CaptureSource.VOICE_WAKE ||
        activeSource == CaptureSource.EARBUD ||
        activeSource == CaptureSource.FLOATING_BUBBLE
    var secondsRemaining by remember { mutableIntStateOf(5) }
    var progressFraction by remember { mutableFloatStateOf(1f) }
    var timerCancelledByUser by remember {
        mutableStateOf(!settings.autoSaveHandsFreeEnabled || !isHandsFreeSource)
    }

    val dictationHelper = remember {
        VoiceDictationHelper(context) { spoken, route, path, engine ->
            rawTranscriptText = spoken
            activeDevice = route.deviceName
            val nextSource = if (route.isExternalHeadset && source == CaptureSource.VOICE_WAKE) {
                CaptureSource.EARBUD
            } else {
                activeSource
            }
            activeSource = nextSource
            wavPath = path
            usedEngine = engine
            val nextHandsFree = nextSource == CaptureSource.VOICE_WAKE ||
                nextSource == CaptureSource.EARBUD ||
                nextSource == CaptureSource.FLOATING_BUBBLE

            if (settings.rewordingEnabled && spoken.trim().length >= 4) {
                stage = OverlayStage.REWORDING
                activeRewordJob?.cancel()
                activeRewordJob = scope.launch {
                    val result = app.rewordingEngine.polish(context, spoken, settings)
                    editedText = result.polishedText
                    wasReworded = result.wasReworded
                    rewordPendingOnSave = !result.rewordSucceeded
                    secondsRemaining = 5
                    progressFraction = 1f
                    timerCancelledByUser = !settings.autoSaveHandsFreeEnabled || !nextHandsFree
                    stage = OverlayStage.REVIEW_5S
                }
            } else {
                editedText = spoken
                wasReworded = false
                rewordPendingOnSave = false
                secondsRemaining = 5
                progressFraction = 1f
                timerCancelledByUser = !settings.autoSaveHandsFreeEnabled || !nextHandsFree
                stage = OverlayStage.REVIEW_5S
            }
        }
    }
    val dictationState by dictationHelper.state.collectAsState()

    fun discardAndDismiss() {
        activeRewordJob?.cancel()
        dictationHelper.stopDictation(cancelOnly = true)
        if (!committedSave) {
            wavPath?.let { File(it).delete() }
        }
        explicitlyDiscarded = true
        onDismiss()
    }

    LaunchedEffect(hasMicPermission, stage) {
        if (prefillText.isNullOrBlank() &&
            stage == OverlayStage.RECORDING &&
            hasMicPermission &&
            !dictationState.isListening &&
            !dictationState.isTranscribing
        ) {
            dictationHelper.startDictation(settings, playStartCueFirst = !startCueAlreadyPlayed)
        }
    }

    LaunchedEffect(dictationState.isTranscribing) {
        if (dictationState.isTranscribing && stage == OverlayStage.RECORDING) {
            stage = OverlayStage.TRANSCRIBING
        }
    }

    LaunchedEffect(stage) {
        onRecordingStateChanged(stage == OverlayStage.RECORDING)
    }

    val autoCountdownActive = stage == OverlayStage.REVIEW_5S &&
        !timerCancelledByUser &&
        settings.autoSaveHandsFreeEnabled &&
        isHandsFreeSource

    LaunchedEffect(stage, timerCancelledByUser, settings.autoSaveHandsFreeEnabled, activeSource) {
        if (autoCountdownActive) {
            val totalMs = 5000L
            val stepMs = 100L
            var elapsed = 0L
            while (elapsed < totalMs && stage == OverlayStage.REVIEW_5S && !timerCancelledByUser) {
                delay(stepMs)
                elapsed += stepMs
                val leftMs = (totalMs - elapsed).coerceAtLeast(0L)
                secondsRemaining = ((leftMs + 999L) / 1000L).toInt()
                progressFraction = leftMs.toFloat() / totalMs.toFloat()
            }
            if (stage == OverlayStage.REVIEW_5S && !timerCancelledByUser && !committedSave && !explicitlyDiscarded) {
                val cleaned = editedText.trim()
                if (cleaned.isNotEmpty()) {
                    committedSave = true
                    stage = OverlayStage.SAVING
                    onCommitSave(
                        cleaned,
                        activeSource,
                        activeDevice,
                        wavPath,
                        usedEngine,
                        rewordPendingOnSave,
                        if (rewordPendingOnSave) rawTranscriptText else null,
                    )
                } else {
                    wavPath?.let { File(it).delete() }
                    explicitlyDiscarded = true
                    onDismiss()
                }
            }
        }
    }

    // Cleanly discard uncommitted audio if dismissed externally (no accidental stub saves).
    DisposableEffect(Unit) {
        onDispose {
            activeRewordJob?.cancel()
            if (!committedSave) {
                dictationHelper.stopDictation(cancelOnly = true)
                wavPath?.let { File(it).delete() }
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
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                when (stage) {
                                    OverlayStage.RECORDING -> MaterialTheme.colorScheme.primary
                                    OverlayStage.TRANSCRIBING, OverlayStage.REWORDING, OverlayStage.SAVING -> MaterialTheme.colorScheme.tertiary
                                    OverlayStage.REVIEW_5S -> MaterialTheme.colorScheme.secondary
                                },
                            ),
                    )
                    Text(
                        text = when (stage) {
                            OverlayStage.RECORDING -> "ScatterMaster Listening"
                            OverlayStage.TRANSCRIBING -> "Transcribing Audio..."
                            OverlayStage.REWORDING -> "Polishing Transcript..."
                            OverlayStage.REVIEW_5S -> if (autoCountdownActive) {
                                "Auto-Save in ${secondsRemaining}s"
                            } else {
                                "Review Note"
                            }
                            OverlayStage.SAVING -> "Classifying Note..."
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { discardAndDismiss() }) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Discard and close",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                        val liveTranscriptScroll = rememberScrollState()
                        LaunchedEffect(dictationState.partialText, stage) {
                            liveTranscriptScroll.animateScrollTo(liveTranscriptScroll.maxValue)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 210.dp, max = 300.dp)
                                .verticalScroll(liveTranscriptScroll),
                        ) {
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
                        Text("  Stop & Review", maxLines = 1, softWrap = false)
                    }
                } else if (stage == OverlayStage.REWORDING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        OutlinedButton(
                            onClick = {
                                activeRewordJob?.cancel()
                                val rawText = rawTranscriptText.ifBlank { editedText }.trim()
                                if (rawText.isNotEmpty() && !committedSave) {
                                    committedSave = true
                                    stage = OverlayStage.SAVING
                                    onCommitSave(
                                        rawText,
                                        activeSource,
                                        activeDevice,
                                        wavPath,
                                        usedEngine,
                                        true,
                                        rawText,
                                    )
                                } else {
                                    discardAndDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Cancel Reword & Save Raw", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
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
                        text = when {
                            stage == OverlayStage.SAVING -> "Classifying note..."
                            autoCountdownActive -> "Auto-saves in ${secondsRemaining}s · Tap Cancel to edit"
                            rewordPendingOnSave -> "AI reword pending (offline/unavailable) · Saved raw will auto-polish later"
                            else -> "Review & edit · Tap Save when ready"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (wasReworded && rawTranscriptText.isNotBlank() && stage == OverlayStage.REVIEW_5S) {
                        AssistChip(
                            onClick = {
                                editedText = rawTranscriptText
                                wasReworded = false
                                rewordPendingOnSave = false
                                timerCancelledByUser = true
                            },
                            label = { Text("Use raw", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        )
                    }
                }
                if (autoCountdownActive) {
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
                        .heightIn(min = 220.dp, max = 320.dp)
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .padding(14.dp)
                        .verticalScroll(rememberScrollState()),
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
                            timerCancelledByUser = true
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 172.dp),
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { discardAndDismiss() },
                        enabled = stage != OverlayStage.SAVING,
                    ) {
                        Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                    }
                    if (autoCountdownActive) {
                        OutlinedButton(
                            onClick = { timerCancelledByUser = true },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" Cancel Auto-Save", maxLines = 1, softWrap = false)
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            val clean = editedText.trim()
                            if (clean.isNotEmpty() && stage != OverlayStage.SAVING && !committedSave) {
                                committedSave = true
                                stage = OverlayStage.SAVING
                                onCommitSave(
                                    clean,
                                    activeSource,
                                    activeDevice,
                                    wavPath,
                                    usedEngine,
                                    rewordPendingOnSave,
                                    if (rewordPendingOnSave) rawTranscriptText else null,
                                )
                            }
                        },
                        enabled = editedText.trim().isNotEmpty() && stage != OverlayStage.SAVING,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                        Text(" Save now", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
