package com.scattermaster.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.analytics.TimeAnalyticsSummary
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.ui.theme.MdSpacing
import com.scattermaster.app.ui.theme.ScatterColors

@Composable
fun RhythmBridgeScreen(
    analytics: TimeAnalyticsSummary,
    captures: List<CaptureWithTrace>,
    synthesisReport: AiSynthesisReport?,
    isSynthesizing: Boolean,
    defaultPageRef: String,
    onDefaultPageRefChange: (String) -> Unit,
    onToggleNotebookSync: (CaptureEntry, String?) -> Unit,
    onRunSynthesis: () -> Unit,
    buildExportText: (NotebookExportFormat, Boolean) -> String,
) {
    val tokens = ScatterColors.tokens
    val context = LocalContext.current
    var selectedFormat by remember { mutableStateOf(NotebookExportFormat.PLAIN_TEXT_DIGEST) }
    var includeTracesInMarkdown by remember { mutableStateOf(true) }
    var pageRefInput by remember(defaultPageRef) { mutableStateOf(defaultPageRef) }
    val cardShape = RoundedCornerShape(tokens.cardRadius)

    val exportPreview = remember(selectedFormat, captures, includeTracesInMarkdown) {
        buildExportText(selectedFormat, includeTracesInMarkdown)
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(exportPreview.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, "Saved export file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val pendingSync = remember(captures) { captures.filter { !it.entry.syncedToNotebook } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(
            start = tokens.screenHorizontal,
            end = tokens.screenHorizontal,
            top = MdSpacing.sm,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.listGap),
    ) {
        item(key = "rhythm_analytics", contentType = "analytics") {
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding)) {
                    Text(
                        text = "Time-based rhythm",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Every capture keeps its local timestamp so you can spot when ideas and habits cluster most naturally.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatCell(label = "Captures", value = "${analytics.totalCaptures}", modifier = Modifier.weight(1f))
                        StatCell(label = "Peak block", value = analytics.peakTimeBlock?.label ?: "None", modifier = Modifier.weight(1f))
                        StatCell(label = "Voice", value = "${analytics.voiceCaptures}", modifier = Modifier.weight(1f))
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "24-hour capture distribution (Rituals vs. Rewards)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    HourlyDistributionChart(
                        analytics = analytics,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        listOf("00:00", "06:00", "12:00", "18:00", "23:00").forEach { hr ->
                            Text(
                                text = hr,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(10.dp))

                    analytics.timeBlockStats.filter { it.total > 0 }.forEach { blockStat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${blockStat.block.label} (${blockStat.block.hoursLabel})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${blockStat.ritualCount} ritual, ${blockStat.rewardCount} reward",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "rhythm_synthesis", contentType = "synthesis") {
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "AI pattern synthesis",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = onRunSynthesis, enabled = !isSynthesizing) {
                            Text(if (isSynthesizing) "Running..." else "Synthesize")
                        }
                    }
                    if (synthesisReport != null) {
                        Text(
                            text = synthesisReport.headline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Themes: ${synthesisReport.keyThemes.joinToString(", ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        synthesisReport.suggestedActions.forEach { action ->
                            Text(
                                text = "• $action",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Text(
                            text = "Tap Synthesize to surface themes, peak focus hours, and recommended ritual promotions.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "rhythm_bridge", contentType = "bridge") {
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding)) {
                    Text(
                        text = "Physical notebook bridge",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${analytics.syncedToNotebookCount} logged in notebook · ${pendingSync.size} waiting for transcription",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = pageRefInput,
                        onValueChange = {
                            pageRefInput = it
                            onDefaultPageRefChange(it)
                        },
                        label = { Text("Current notebook page / spread") },
                        placeholder = { Text("e.g., p. 20") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (pendingSync.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        pendingSync.take(5).forEach { (entry, _) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleNotebookSync(entry, pageRefInput) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "Mark transcribed",
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.rawText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "${entry.localDate} · ${entry.bucket.displayName} · Tap to mark on $pageRefInput",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        item(key = "rhythm_export", contentType = "export") {
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding)) {
                    Text(
                        text = "Export for AI or notebook",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    NotebookExportFormat.entries.forEach { format ->
                        val selected = selectedFormat == format
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .clickable { selectedFormat = format },
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = format.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }

                    if (selectedFormat == NotebookExportFormat.STRUCTURED_MARKDOWN) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { includeTracesInMarkdown = !includeTracesInMarkdown },
                        ) {
                            Checkbox(
                                checked = includeTracesInMarkdown,
                                onCheckedChange = { includeTracesInMarkdown = it },
                            )
                            Text(
                                text = "Include AI classification trace reasoning",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = exportPreview.take(420) + if (exportPreview.length > 420) "\n..." else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("ScatterMaster Export", exportPreview))
                                Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Copy")
                        }

                        FilledTonalButton(
                            onClick = {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "ScatterMaster Export")
                                    putExtra(Intent.EXTRA_TEXT, exportPreview)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share ScatterMaster export"))
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Share")
                        }

                        OutlinedButton(
                            onClick = {
                                createDocumentLauncher.launch("scattermaster-export.${selectedFormat.fileExtension}")
                            },
                        ) {
                            Icon(Icons.Rounded.SaveAlt, contentDescription = "Save file", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HourlyDistributionChart(
    analytics: TimeAnalyticsSummary,
    modifier: Modifier = Modifier,
) {
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val emptyBarColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val ritualColor = MaterialTheme.colorScheme.secondary
    val rewardColor = MaterialTheme.colorScheme.tertiary
    val maxVal = (analytics.hourlyStats.maxOfOrNull { it.total } ?: 1).coerceAtLeast(1)

    Canvas(modifier = modifier) {
        val barSlot = size.width / 24f
        val barWidth = (barSlot * 0.68f).coerceAtLeast(2f)
        val baseLine = size.height - 2f

        drawLine(
            color = axisColor,
            start = Offset(0f, baseLine),
            end = Offset(size.width, baseLine),
            strokeWidth = 1.5f,
        )

        analytics.hourlyStats.forEachIndexed { idx, stat ->
            val x = idx * barSlot + (barSlot - barWidth) / 2f
            if (stat.total == 0) {
                drawRect(
                    color = emptyBarColor,
                    topLeft = Offset(x, baseLine - 4f),
                    size = Size(barWidth, 4f),
                )
            } else {
                val totalH = (stat.total.toFloat() / maxVal) * (baseLine - 8f)
                val ritualH = totalH * (stat.ritualCount.toFloat() / stat.total)
                val rewardH = totalH - ritualH

                if (ritualH > 0f) {
                    drawRect(
                        color = ritualColor,
                        topLeft = Offset(x, baseLine - ritualH),
                        size = Size(barWidth, ritualH),
                    )
                }
                if (rewardH > 0f) {
                    drawRect(
                        color = rewardColor,
                        topLeft = Offset(x, baseLine - ritualH - rewardH),
                        size = Size(barWidth, rewardH),
                    )
                }
            }
        }
    }
}
