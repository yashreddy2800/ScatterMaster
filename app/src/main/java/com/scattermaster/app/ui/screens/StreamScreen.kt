package com.scattermaster.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.ui.StreamFilter
import com.scattermaster.app.ui.theme.ScatterColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun StreamScreen(
    captures: List<CaptureWithTrace>,
    searchQuery: String,
    activeFilter: StreamFilter,
    synthesisReport: AiSynthesisReport?,
    isSynthesizing: Boolean,
    onSearchChange: (String) -> Unit,
    onFilterChange: (StreamFilter) -> Unit,
    onInspectTrace: (CaptureWithTrace) -> Unit,
    onToggleNotebookSync: (CaptureEntry) -> Unit,
    onDeleteCapture: (String) -> Unit,
    onRunSynthesis: () -> Unit,
    onOpenQuickCapture: () -> Unit,
) {
    val palette = ScatterColors.palette
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }

    val filtered = remember(captures, searchQuery, activeFilter) {
        captures.filter { item ->
            val matchesFilter = when (activeFilter) {
                StreamFilter.ALL -> true
                StreamFilter.DAILY_RITUAL -> item.entry.bucket == BucketType.DAILY_RITUAL
                StreamFilter.MILESTONE_REWARD -> item.entry.bucket == BucketType.MILESTONE_REWARD
                StreamFilter.PENDING_NOTEBOOK -> !item.entry.syncedToNotebook
            }
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                item.entry.rawText.lowercase().contains(q) ||
                item.entry.tags.any { it.lowercase().contains(q) } ||
                (item.trace?.matchedSignals?.any { it.lowercase().contains(q) } == true)
            matchesFilter && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 96.dp),
    ) {
        item {
            // Search & filter bar
            Surface(
                color = palette.sheet,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = palette.graphite,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search thoughts, tags, or AI signals",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.graphite.copy(alpha = 0.7f),
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.ink),
                            cursorBrush = SolidColor(palette.indigo),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StreamFilter.entries.forEach { filter ->
                    val selected = filter == activeFilter
                    Surface(
                        modifier = Modifier.clickable { onFilterChange(filter) },
                        color = if (selected) palette.indigo else palette.sheet,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (selected) palette.indigo else palette.hairline),
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) palette.sheet else palette.graphite,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Quiet AI Synthesis strip
            Surface(
                color = palette.sheet,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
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
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = palette.indigo,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = synthesisReport?.engine ?: "Scatterfocus synthesis",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.indigo,
                            )
                        }
                        TextButton(
                            onClick = onRunSynthesis,
                            enabled = !isSynthesizing,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (isSynthesizing) "Synthesizing..." else if (synthesisReport == null) "Surface patterns" else "Refresh",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.indigo,
                            )
                        }
                    }

                    if (synthesisReport != null) {
                        Text(
                            text = synthesisReport.headline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.ink,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = synthesisReport.timePatternInsight,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.graphite,
                        )
                    } else {
                        Text(
                            text = "Pull from either bottom corner, say your wake phrase, or tap Surface patterns to summarize recurring themes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.graphite,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    color = palette.sheet,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(
                            text = "No matching thoughts yet",
                            style = MaterialTheme.typography.headlineSmall,
                            color = palette.ink,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Pull inward from the bottom-left or bottom-right corner to jot a thought without breaking focus.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.graphite,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(onClick = onOpenQuickCapture) {
                            Text("Open quick notepad", color = palette.indigo)
                        }
                    }
                }
            }
        } else {
            items(filtered, key = { it.entry.id }) { item ->
                LedgerCaptureRow(
                    item = item,
                    timeFormatter = timeFormatter,
                    onInspectTrace = { onInspectTrace(item) },
                    onToggleNotebookSync = { onToggleNotebookSync(item.entry) },
                    onDelete = { onDeleteCapture(item.entry.id) },
                )
                HorizontalDivider(color = palette.hairline)
            }
        }
    }
}

@Composable
private fun LedgerCaptureRow(
    item: CaptureWithTrace,
    timeFormatter: DateTimeFormatter,
    onInspectTrace: () -> Unit,
    onToggleNotebookSync: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = ScatterColors.palette
    val entry = item.entry
    val trace = item.trace
    val isRitual = entry.bucket == BucketType.DAILY_RITUAL
    val bucketAccent = if (isRitual) palette.ritualTeal else palette.rewardBrass
    val bucketTint = if (isRitual) palette.ritualTint else palette.rewardTint
    val clock = remember(entry.createdAtEpochMs) {
        timeFormatter.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(ZoneId.systemDefault()))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspectTrace)
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Left ruled-margin indicator
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(64.dp)
                .background(bucketAccent, RoundedCornerShape(2.dp)),
        )

        Column(modifier = Modifier.weight(1f)) {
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
                        text = clock,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.graphite,
                    )
                    Surface(
                        color = bucketTint,
                        shape = RoundedCornerShape(5.dp),
                    ) {
                        Text(
                            text = entry.bucket.displayName,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = bucketAccent,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = entry.source.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.graphite,
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete entry",
                        tint = palette.graphite.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = entry.rawText,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.ink,
            )

            if (trace != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = trace.reasoningSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.graphite,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.clickable(onClick = onInspectTrace),
                    color = palette.inset,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = trace?.let {
                            "Why? ${(it.confidence * 100).toInt()}% trace"
                        } ?: "Inspect trace",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.indigo,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Surface(
                    modifier = Modifier.clickable(onClick = onToggleNotebookSync),
                    color = if (entry.syncedToNotebook) palette.ritualTint else palette.sheet,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(
                        1.dp,
                        if (entry.syncedToNotebook) palette.ritualTeal else palette.hairline,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (entry.syncedToNotebook) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            tint = if (entry.syncedToNotebook) palette.ritualTeal else palette.graphite,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (entry.syncedToNotebook) {
                                "Notebook ${entry.notebookPageRef ?: "synced"}"
                            } else {
                                "Log to notebook"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (entry.syncedToNotebook) palette.ritualTeal else palette.graphite,
                        )
                    }
                }
            }
        }
    }
}
