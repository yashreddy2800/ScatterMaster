package com.scattermaster.app.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.capture.AudioWavRecorder
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.ui.theme.ScatterColors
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
    onReclassifyWithAi: () -> Unit,
    onPromoteToRitual: () -> Unit,
    onPromoteToReward: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    val context = LocalContext.current
    val entry = item.entry
    val trace = item.trace
    val formatter = DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm:ss")
    val formattedTimestamp = formatter.format(
        Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(ZoneId.systemDefault()),
    )

    val audioPlayer = remember { AudioWavRecorder(context) }
    var isPlayingAudio by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(entry.id) {
        onDispose { audioPlayer.stopPlayback() }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = palette.sheet,
        border = BorderStroke(1.dp, palette.hairline),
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
                    color = palette.ink,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close trace", tint = palette.graphite)
                }
            }

            Text(
                text = formattedTimestamp,
                style = MaterialTheme.typography.labelSmall,
                color = palette.graphite,
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Original thought text
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = entry.rawText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.ink,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Captured via ${entry.source.displayName}${entry.audioDeviceName?.let { " ($it)" } ?: ""} during ${entry.timeBlock.label} on ${entry.deviceOrigin}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.graphite,
                    )
                    if (!entry.mediaSummary.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Media: ${entry.mediaSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.indigo,
                        )
                    }
                    if (!entry.transcriptionEngine.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Transcription: ${entry.transcriptionEngine}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.ritualTeal,
                        )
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
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlayingAudio) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                            )
                            Text(if (isPlayingAudio) "Stop raw audio" else "Play saved WAV recording")
                        }
                        playbackError?.let { err ->
                            Text(text = err, style = MaterialTheme.typography.labelSmall, color = palette.crimsonNote)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (trace != null) {
                Text(
                    text = "Why it landed in ${trace.finalBucket.displayName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = trace.reasoningSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.ink,
                )

                if (!trace.crossReferenceSummary.isNullOrBlank() || trace.crossReferencedEntryIds.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val linkedItems = remember(trace.crossReferencedEntryIds, allCaptures) {
                        val byId = allCaptures.associateBy { it.entry.id }
                        trace.crossReferencedEntryIds.mapNotNull { byId[it] }
                    }
                    Surface(
                        color = palette.inset.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Cross-referenced context (${trace.crossReferencedEntryIds.size} node${if (trace.crossReferencedEntryIds.size == 1) "" else "s"})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.indigo,
                            )
                            trace.crossReferenceSummary?.let { summary ->
                                Text(text = summary, style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                            }
                            linkedItems.forEach { linked ->
                                Surface(
                                    color = palette.canvas,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, palette.hairline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onInspectLinkedCapture(linked) },
                                ) {
                                    Column(modifier = Modifier.padding(9.dp)) {
                                        Text(
                                            text = "${linked.entry.localDate} · ${linked.entry.bucket.displayName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.indigo,
                                        )
                                        Text(
                                            text = linked.entry.rawText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.ink,
                                            maxLines = 2,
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
                        color = palette.inset.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Date & thought-space placement",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.indigo,
                            )
                            trace.dateResolutionSummary?.let {
                                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = palette.ink)
                            }
                            trace.placementSummary?.let {
                                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = palette.graphite)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Score comparison meter
                ScoreComparisonBar(
                    ritualScore = trace.ritualScore,
                    rewardScore = trace.rewardScore,
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Signals extracted from your words",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.graphite,
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    trace.matchedSignals.forEach { signal ->
                        Surface(
                            color = palette.inset,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = signal,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.ink,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    color = palette.canvas,
                    shape = RoundedCornerShape(10.dp),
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
                                "${trace.finalBucket.displayName}${trace.overrideReason?.let { " — $it" } ?: ""}",
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = palette.hairline)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Adjust bucket or promote",
                style = MaterialTheme.typography.labelMedium,
                color = palette.graphite,
            )
            Spacer(modifier = Modifier.height(8.dp))

            val otherBucket = if (entry.bucket == BucketType.DAILY_RITUAL) {
                BucketType.MILESTONE_REWARD
            } else {
                BucketType.DAILY_RITUAL
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onOverrideBucket(otherBucket) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.hairline),
                ) {
                    Text(
                        text = "Move to ${otherBucket.displayName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink,
                    )
                }
                OutlinedButton(
                    onClick = onReclassifyWithAi,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, palette.indigo),
                ) {
                    Text(
                        text = if (hasVerifiedAi) "Re-run AI judgment" else "Re-run heuristic",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.indigo,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (entry.bucket == BucketType.DAILY_RITUAL && entry.promotedRitualId == null) {
                Button(
                    onClick = onPromoteToRitual,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.ritualTeal),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Add to active Daily Rituals", color = palette.sheet)
                }
            } else if (entry.bucket == BucketType.MILESTONE_REWARD && entry.promotedRewardId == null) {
                Button(
                    onClick = onPromoteToReward,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.rewardBrass),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Track as Milestone Reward", color = palette.sheet)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ScoreComparisonBar(
    ritualScore: Float,
    rewardScore: Float,
) {
    val palette = ScatterColors.palette
    val total = (ritualScore + rewardScore).coerceAtLeast(0.01f)
    val ritualRatio = (ritualScore / total).coerceIn(0.05f, 0.95f)
    val rewardRatio = (1f - ritualRatio).coerceIn(0.05f, 0.95f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Ritual score ${(ritualScore * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = palette.ritualTeal,
            )
            Text(
                text = "Reward score ${(rewardScore * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = palette.rewardBrass,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            Box(
                modifier = Modifier
                    .weight(ritualRatio)
                    .fillMaxHeight()
                    .background(palette.ritualTeal),
            )
            Box(
                modifier = Modifier
                    .weight(rewardRatio)
                    .fillMaxHeight()
                    .background(palette.rewardBrass),
            )
        }
    }
}

@Composable
private fun TraceMetaRow(label: String, value: String) {
    val palette = ScatterColors.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = palette.graphite)
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = palette.ink,
        )
    }
}
