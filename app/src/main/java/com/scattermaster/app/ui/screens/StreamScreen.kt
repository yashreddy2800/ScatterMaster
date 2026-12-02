package com.scattermaster.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.TimeBlock
import com.scattermaster.app.ui.StreamFilter
import com.scattermaster.app.ui.components.bucketBadgeColors
import com.scattermaster.app.ui.components.rememberHighlightedThought
import com.scattermaster.app.ui.theme.MdSpacing
import com.scattermaster.app.ui.theme.ScatterColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun StreamScreen(
    captures: List<CaptureWithTrace>,
    bucketCounts: Map<StreamFilter, Int> = emptyMap(),
    searchQuery: String,
    activeFilter: StreamFilter,
    synthesisReport: AiSynthesisReport?,
    isSynthesizing: Boolean,
    onSearchChange: (String) -> Unit,
    onFilterChange: (StreamFilter) -> Unit,
    onInspectTrace: (CaptureWithTrace) -> Unit,
    onDeleteCapture: (String) -> Unit,
    onRunSynthesis: () -> Unit,
    onOpenQuickCapture: () -> Unit,
) {
    val context = LocalContext.current
    val tokens = ScatterColors.tokens
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val cardShape = RoundedCornerShape(tokens.cardRadius)

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var pendingDeleteItem by remember { mutableStateOf<CaptureWithTrace?>(null) }

    fun copyNotesToClipboard(text: String, toastMessage: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("ScatterMaster Notes", text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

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
        item(key = "stream_controls", contentType = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(MdSpacing.sm)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search thoughts, tags, or AI reasoning") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
                ) {
                    StreamFilter.entries.forEach { filter ->
                        val selected = activeFilter == filter
                        val count = bucketCounts[filter] ?: if (filter == StreamFilter.ALL) captures.size else 0
                        FilterChip(
                            selected = selected,
                            onClick = { onFilterChange(filter) },
                            label = {
                                Text(
                                    "${filter.label} ($count)",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                        )
                    }
                }

                // Section header with bracket count + batch selection toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${activeFilter.label} (${captures.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (captures.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                selectionMode = !selectionMode
                                if (!selectionMode) selectedIds = emptySet()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (selectionMode) " Done" else " Select",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }

                if (selectionMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${selectedIds.size} selected",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(
                                        onClick = { selectedIds = captures.map { it.entry.id }.toSet() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text("Select All", maxLines = 1)
                                    }
                                    TextButton(
                                        onClick = { selectedIds = emptySet() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text("Clear", maxLines = 1)
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val selectedItems = captures.filter { it.entry.id in selectedIds }
                                OutlinedButton(
                                    onClick = {
                                        val payload = selectedItems.joinToString("\n\n---\n\n") { it.entry.rawText }
                                        copyNotesToClipboard(payload, "Copied ${selectedItems.size} note(s)")
                                        selectionMode = false
                                        selectedIds = emptySet()
                                    },
                                    enabled = selectedItems.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Text(" Copy Notes", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val payload = selectedItems.joinToString("\n\n---\n\n") { item ->
                                            val buckets = (item.trace?.assignedBuckets?.takeIf { it.isNotEmpty() }
                                                ?: listOf(item.entry.bucket)).joinToString(", ") { it.displayName }
                                            "[${item.entry.localDate} · $buckets]\n${item.entry.rawText}"
                                        }
                                        copyNotesToClipboard(payload, "Copied ${selectedItems.size} note(s) with tags")
                                        selectionMode = false
                                        selectedIds = emptySet()
                                    },
                                    enabled = selectedItems.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Text(" Copy + Tags", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                // Tonal AI Insight card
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
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = synthesisReport?.engine ?: "Scatterfocus insights",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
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
                                )
                            }
                        }

                        if (synthesisReport != null) {
                            Text(
                                text = synthesisReport.headline,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = synthesisReport.timePatternInsight,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = "Tap the floating bubble, press Quick Notepad, or say \"Hey Notepad\" on lock screen to capture.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (captures.isEmpty()) {
            item(key = "stream_empty", contentType = "empty") {
                Card(
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text(
                            text = "No matching thoughts yet",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Capture a quick voice note or jot any raw thought — AI classifies it across Rituals, Rewards, High-Value Ideas, and Others.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        FilledTonalButton(onClick = onOpenQuickCapture) {
                            Text("Open Quick Notepad", maxLines = 1)
                        }
                    }
                }
            }
        } else {
            items(
                items = captures,
                key = { it.entry.id },
                contentType = { "capture_card" },
            ) { item ->
                val isSelected = item.entry.id in selectedIds
                ExpressiveCaptureCard(
                    item = item,
                    timeFormatter = timeFormatter,
                    cardShape = cardShape,
                    selectionMode = selectionMode,
                    isSelected = isSelected,
                    onClick = {
                        if (selectionMode) {
                            selectedIds = if (isSelected) selectedIds - item.entry.id else selectedIds + item.entry.id
                        } else {
                            onInspectTrace(item)
                        }
                    },
                    onLongClick = {
                        selectionMode = true
                        selectedIds = if (isSelected) selectedIds - item.entry.id else selectedIds + item.entry.id
                    },
                    onCopy = {
                        copyNotesToClipboard(item.entry.rawText, "Copied note")
                    },
                    onDelete = { pendingDeleteItem = item },
                )
            }
        }
    }

    val itemToDelete = pendingDeleteItem
    if (itemToDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteItem = null },
            title = { Text("Delete thought?") },
            text = {
                Text(
                    text = itemToDelete.entry.rawText.take(160) +
                        if (itemToDelete.entry.rawText.length > 160) "..." else "",
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCapture(itemToDelete.entry.id)
                        pendingDeleteItem = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteItem = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ExpressiveCaptureCard(
    item: CaptureWithTrace,
    timeFormatter: DateTimeFormatter,
    cardShape: RoundedCornerShape,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = ScatterColors.tokens
    val entry = item.entry
    val trace = item.trace
    val displayBuckets = remember(entry.bucket, trace?.assignedBuckets) {
        (trace?.assignedBuckets?.takeIf { it.isNotEmpty() } ?: listOf(entry.bucket)).distinct()
    }
    val highlightedText = rememberHighlightedThought(
        rawText = entry.rawText,
        spans = trace?.bucketSpans.orEmpty(),
    )

    val clock = remember(entry.createdAtEpochMs, entry.hourOfDay, entry.timeBlock, entry.localDate) {
        if (entry.hourOfDay < 0 || entry.timeBlock == TimeBlock.UNCLASSIFIED) {
            "${entry.localDate} · Time unclassified"
        } else {
            timeFormatter.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(ZoneId.systemDefault()))
        }
    }

    Card(
        shape = cardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Column(modifier = Modifier.padding(tokens.cardPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (selectionMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onClick() },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = "$clock · ${entry.source.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy note",
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete entry",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                displayBuckets.forEach { bucket ->
                    val (badgeBg, badgeFg) = bucketBadgeColors(bucket)
                    Surface(color = badgeBg, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = bucket.displayName,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(MdSpacing.sm))

            Text(
                text = highlightedText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable(onClick = onClick),
                ) {
                    Text(
                        text = trace?.let { "Why? ${(it.confidence * 100).toInt()}% trace" } ?: "Inspect trace",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
                if (entry.rewordPending) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "Reword pending",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}
