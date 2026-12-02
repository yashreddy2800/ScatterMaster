package com.scattermaster.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scattermaster.app.capture.AudioWavRecorder
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureWithTrace
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TraceInspectorSheet(
    item: CaptureWithTrace,
    allCaptures: List<CaptureWithTrace> = emptyList(),
    hasVerifiedAi: Boolean,
    onInspectLinkedCapture: (CaptureWithTrace) -> Unit = {},
    onOverrideBucket: (BucketType) -> Unit,
    onToggleAssignedBucket: (BucketType) -> Unit = onOverrideBucket,
    onReclassifyWithAi: () -> Unit,
    onRetryPendingReword: () -> Unit = {},
    onPromoteToRitual: () -> Unit,
    onPromoteToReward: () -> Unit,
    onDeleteCapture: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val entry = item.entry
    val trace = item.trace
    val formatter = DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm:ss")
    val formattedTimestamp = if (entry.hourOfDay < 0 || entry.timeBlock == com.scattermaster.app.data.model.TimeBlock.UNCLASSIFIED) {
        "${entry.localDate} · Time unclassified · ${entry.source.displayName}"
    } else {
        formatter.format(
            Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(ZoneId.systemDefault()),
        )
    }

    val audioPlayer = remember { AudioWavRecorder(context) }
    var isPlayingAudio by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var confirmDeleteOpen by remember { mutableStateOf(false) }

    val highlightedText = rememberHighlightedThought(
        rawText = entry.rawText,
        spans = trace?.bucketSpans.orEmpty(),
    )
    val activeBuckets = remember(entry.bucket, trace?.assignedBuckets) {
        (trace?.assignedBuckets?.takeIf { it.isNotEmpty() } ?: listOf(entry.bucket)).distinct()
    }

    DisposableEffect(entry.id) {
        onDispose { audioPlayer.stopPlayback() }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Classification trace",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("ScatterMaster Note", entry.rawText))
                            Toast.makeText(context, "Copied note", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(
                            Icons.Rounded.ContentCopy,
                            contentDescription = "Copy note",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (onDeleteCapture != null) {
                        IconButton(onClick = { confirmDeleteOpen = true }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete thought",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close trace",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Text(
                text = formattedTimestamp,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = highlightedText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Captured via ${entry.source.displayName}${entry.audioDeviceName?.let { " ($it)" } ?: ""} during ${entry.timeBlock.label} on ${entry.deviceOrigin}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!entry.mediaSummary.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Media: ${entry.mediaSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (!entry.transcriptionEngine.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Transcription: ${entry.transcriptionEngine}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (entry.rewordPending) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = onRetryPendingReword,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                            Text("  Retry AI Reword Now", maxLines = 1)
                        }
                    }
                    val audioPath = entry.audioFilePath
                    if (!audioPath.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                if (isPlayingAudio) {
                                    audioPlayer.stopPlayback()
                                    isPlayingAudio = false
                                } else {
                                    playbackError = null
                                    isPlayingAudio = true
                                    audioPlayer.playFile(
                                        path = audioPath,
                                        onCompletion = { isPlayingAudio = false },
                                        onError = { msg ->
                                            isPlayingAudio = false
                                            playbackError = msg
                                        },
                                    )
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlayingAudio) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                            )
                            Text(if (isPlayingAudio) "Stop raw audio" else "Play saved WAV recording")
                        }
                        playbackError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (trace != null) {
                Text(
                    text = "Tagged as ${activeBuckets.joinToString(" + ") { it.displayName }}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = trace.reasoningSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (trace.bucketSpans.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Category word spans (${trace.bucketSpans.size})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            trace.bucketSpans.forEach { span ->
                                val (bg, fg) = bucketBadgeColors(span.bucket)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = span.bucket.displayName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = fg,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "\"${span.phrase}\"",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (span.reason.isNotBlank()) {
                                            Text(
                                                text = span.reason,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!trace.crossReferenceSummary.isNullOrBlank() || trace.crossReferencedEntryIds.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val linkedItems = remember(trace.crossReferencedEntryIds, allCaptures) {
                        val byId = allCaptures.associateBy { it.entry.id }
                        trace.crossReferencedEntryIds.mapNotNull { byId[it] }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Cross-referenced context (${trace.crossReferencedEntryIds.size} note${if (trace.crossReferencedEntryIds.size == 1) "" else "s"})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            trace.crossReferenceSummary?.let { summary ->
                                Text(text = summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            }
                            linkedItems.forEach { linked ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onInspectLinkedCapture(linked) },
                                ) {
                                    Column(modifier = Modifier.padding(9.dp)) {
                                        Text(
                                            text = "${linked.entry.localDate} · ${linked.entry.bucket.displayName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = linked.entry.rawText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!trace.dateResolutionSummary.isNullOrBlank() || !trace.placementSummary.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Date & thought-space placement",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            trace.dateResolutionSummary?.let {
                                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            }
                            trace.placementSummary?.let {
                                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                ScoreComparisonBar(
                    ritualScore = trace.ritualScore,
                    rewardScore = trace.rewardScore,
                    ideaScore = trace.ideaScore,
                    gratitudeScore = trace.gratitudeScore,
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Signals extracted from your words",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    trace.matchedSignals.forEach { signal ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = signal,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TraceMetaRow("Engine", "${trace.engine} (${trace.modelVersion})")
                        TraceMetaRow("Confidence", "${(trace.confidence * 100).toInt()}%")
                        TraceMetaRow("Latency", "${trace.latencyMs} ms")
                        TraceMetaRow("Initial AI pick", trace.initialBucket.displayName)
                        if (trace.wasManuallyOverridden) {
                            TraceMetaRow(
                                "Manual override",
                                "${activeBuckets.joinToString(", ") { it.displayName }}${trace.overrideReason?.let { " — $it" } ?: ""}",
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Assigned categories (tap to toggle multiple) or re-run AI",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BucketType.entries.forEach { bucket ->
                    FilterChip(
                        selected = bucket in activeBuckets,
                        onClick = { onToggleAssignedBucket(bucket) },
                        label = { Text(bucket.displayName, maxLines = 1) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = onReclassifyWithAi,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = if (hasVerifiedAi) "Re-run AI judgment (with your prompt)" else "Re-run heuristic",
                    maxLines = 1,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (BucketType.DAILY_RITUAL in activeBuckets && entry.promotedRitualId == null) {
                Button(
                    onClick = onPromoteToRitual,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Add to active Daily Rituals", maxLines = 1)
                }
            } else if (BucketType.MILESTONE_REWARD in activeBuckets && entry.promotedRewardId == null) {
                Button(
                    onClick = onPromoteToReward,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Track as Milestone Reward", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (confirmDeleteOpen && onDeleteCapture != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteOpen = false },
            title = { Text("Delete Thought?") },
            text = {
                Text(
                    "\"${entry.rawText.take(120)}\"\n\nThis permanently removes this thought across synced devices.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteOpen = false
                        onDeleteCapture()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteOpen = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ScoreComparisonBar(
    ritualScore: Float,
    rewardScore: Float,
    ideaScore: Float,
    gratitudeScore: Float,
) {
    val total = (ritualScore + rewardScore + ideaScore + gratitudeScore).coerceAtLeast(0.01f)
    val ritualWeight = (ritualScore / total).coerceAtLeast(0.04f)
    val rewardWeight = (rewardScore / total).coerceAtLeast(0.04f)
    val ideaWeight = (ideaScore / total).coerceAtLeast(0.04f)
    val gratitudeWeight = (gratitudeScore / total).coerceAtLeast(0.04f)
    val gratitudeBarColor = Color(0xFFAD1457)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Ritual ${(ritualScore * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
            )
            Text(
                text = "Reward ${(rewardScore * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
            )
            Text(
                text = "Idea ${(ideaScore * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
            Text(
                text = "Grat ${(gratitudeScore * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = gratitudeBarColor,
                maxLines = 1,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            Box(modifier = Modifier.weight(ritualWeight).fillMaxHeight().background(MaterialTheme.colorScheme.secondary))
            Box(modifier = Modifier.weight(rewardWeight).fillMaxHeight().background(MaterialTheme.colorScheme.tertiary))
            Box(modifier = Modifier.weight(ideaWeight).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            Box(modifier = Modifier.weight(gratitudeWeight).fillMaxHeight().background(gratitudeBarColor))
        }
    }
}

@Composable
private fun TraceMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
