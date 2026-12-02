package com.scattermaster.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.ExportDatePreset
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.export.NotebookBridgeExporter
import com.scattermaster.app.ui.theme.MdSpacing
import com.scattermaster.app.ui.theme.ScatterColors
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    captures: List<CaptureWithTrace>,
    rituals: List<DailyRitual>,
    checkIns: List<RitualCheckIn>,
    rewards: List<MilestoneReward>,
    onImportJsonUri: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val tokens = ScatterColors.tokens

    var selectedPreset by remember { mutableStateOf(ExportDatePreset.ALL) }
    var customStartDate by remember { mutableStateOf(LocalDate.now().minusDays(6)) }
    var customEndDate by remember { mutableStateOf(LocalDate.now()) }
    var pickingStartDate by remember { mutableStateOf(false) }
    var pickingEndDate by remember { mutableStateOf(false) }
    var bucketFilter by remember { mutableStateOf<BucketType?>(null) }

    var selectedFormat by remember { mutableStateOf(NotebookExportFormat.FULL_JSON) }
    var includeTraces by remember { mutableStateOf(true) }

    val filteredItems = remember(captures, selectedPreset, customStartDate, customEndDate, bucketFilter) {
        NotebookBridgeExporter.filterForExport(
            items = captures,
            preset = selectedPreset,
            customStartDateIso = customStartDate.toString(),
            customEndDateIso = customEndDate.toString(),
            bucketFilter = bucketFilter,
        )
    }

    val resolvedRange = remember(selectedPreset, customStartDate, customEndDate) {
        NotebookBridgeExporter.resolveDateRange(
            preset = selectedPreset,
            customStartDateIso = customStartDate.toString(),
            customEndDateIso = customEndDate.toString(),
        )
    }

    val exportText = remember(filteredItems, rituals, checkIns, rewards, selectedFormat, includeTraces) {
        NotebookBridgeExporter.export(
            format = selectedFormat,
            items = filteredItems,
            rituals = rituals,
            checkIns = checkIns,
            rewards = rewards,
            includeTracesInMarkdown = includeTraces,
        )
    }

    fun writeUri(uri: Uri?, label: String) {
        if (uri == null) return
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(exportText.toByteArray(Charsets.UTF_8))
            }
            Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(context, "Save failed: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { writeUri(it, "Saved native .json") }
    val saveJsonl = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { writeUri(it, "Saved .jsonl") }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { writeUri(it, "Saved .csv") }
    val saveMd = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { writeUri(it, "Saved .md") }
    val saveTxt = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { writeUri(it, "Saved .txt") }
    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportJsonUri(uri)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(
            start = tokens.screenHorizontal,
            end = tokens.screenHorizontal,
            top = MdSpacing.sm,
            bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(tokens.listGap),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Export & Backup", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = "Export machine-readable archives filtered by custom date range or category.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Date Range Filter Card
        item {
            Card(
                shape = RoundedCornerShape(tokens.cardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Date Range", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExportDatePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
                                label = { Text(preset.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }

                    if (selectedPreset == ExportDatePreset.CUSTOM_RANGE) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { pickingStartDate = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("From: $customStartDate", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { pickingEndDate = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("To: $customEndDate", maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    val rangeLabel = if (resolvedRange.first == null && resolvedRange.second == null) {
                        "All dates"
                    } else {
                        "${resolvedRange.first} → ${resolvedRange.second}"
                    }
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = "${filteredItems.size} of ${captures.size} thoughts selected ($rangeLabel)",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    Text("Category Filter", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = bucketFilter == null,
                            onClick = { bucketFilter = null },
                            label = { Text("All Categories", maxLines = 1, softWrap = false) },
                        )
                        BucketType.entries.forEach { bucket ->
                            FilterChip(
                                selected = bucketFilter == bucket,
                                onClick = { bucketFilter = bucket },
                                label = { Text(bucket.displayName, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }
            }
        }

        // Format Selection & Actions Card
        item {
            Card(
                shape = RoundedCornerShape(tokens.cardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Export Format", style = MaterialTheme.typography.titleMedium)

                    NotebookExportFormat.entries.forEach { fmt ->
                        val selected = selectedFormat == fmt
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedFormat = fmt },
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = fmt.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }

                    if (selectedFormat != NotebookExportFormat.PLAIN_TEXT_DIGEST) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { includeTraces = !includeTraces },
                        ) {
                            Checkbox(checked = includeTraces, onCheckedChange = { includeTraces = it })
                            Text("Include AI classification trace & confidence", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = exportText.take(420) + if (exportText.length > 420) "\n..." else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("ScatterMaster Export", exportText))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Copy", maxLines = 1, softWrap = false)
                            }
                            FilledTonalButton(
                                onClick = {
                                    val name = "scattermaster-export.${selectedFormat.fileExtension}"
                                    val mime = NotebookBridgeExporter.mimeTypeFor(selectedFormat)
                                    val f = File(context.cacheDir, name)
                                    runCatching {
                                        f.writeText(exportText, Charsets.UTF_8)
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = mime
                                            putExtra(Intent.EXTRA_SUBJECT, "ScatterMaster Export ($name)")
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share $name"))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Share", maxLines = 1, softWrap = false)
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val name = "scattermaster-export.${selectedFormat.fileExtension}"
                                    when (selectedFormat) {
                                        NotebookExportFormat.FULL_JSON -> saveJson.launch(name)
                                        NotebookExportFormat.JSON_LINES -> saveJsonl.launch(name)
                                        NotebookExportFormat.CSV_SPREADSHEET -> saveCsv.launch(name)
                                        NotebookExportFormat.STRUCTURED_MARKDOWN -> saveMd.launch(name)
                                        NotebookExportFormat.PLAIN_TEXT_DIGEST -> saveTxt.launch(name)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Save .${selectedFormat.fileExtension}", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { importJson.launch(arrayOf("application/json", "text/json")) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Import .json", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingStartDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = customStartDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingStartDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { ms ->
                            customStartDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        pickingStartDate = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { pickingStartDate = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = state)
        }
    }

    if (pickingEndDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = customEndDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingEndDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { ms ->
                            customEndDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        }
                        pickingEndDate = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { pickingEndDate = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = state)
        }
    }
}
