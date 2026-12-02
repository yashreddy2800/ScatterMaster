package com.scattermaster.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.stt.LocalModelKind
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState
import com.scattermaster.app.ui.theme.ScatterColors

private enum class CatalogFilter(val label: String) {
    ALL("All"),
    STREAMING("True Streaming"),
    MULTILINGUAL("Multilingual"),
    INSTALLED("Installed"),
}

private enum class CatalogSort(val label: String) {
    RECOMMENDED("Recommended"),
    SPEED("Fastest"),
    ACCURACY("Most Accurate"),
    SIZE("Smallest"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalModelCatalogSheet(
    models: List<LocalModelSpec>,
    installStates: Map<String, ModelInstallState>,
    selectedModelId: String,
    isRefreshingCatalog: Boolean,
    catalogStatusMessage: String,
    onRefreshCatalog: () -> Unit,
    onDownload: (LocalModelSpec) -> Unit,
    onCancelDownload: (String) -> Unit,
    onSelectActive: (String) -> Unit,
    onUninstall: (LocalModelSpec) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(CatalogFilter.ALL) }
    var sort by remember { mutableStateOf(CatalogSort.RECOMMENDED) }

    val filtered = remember(models, installStates, search, filter, sort) {
        models.filter { spec ->
            val st = installStates[spec.id] ?: ModelInstallState.NotInstalled
            val matchesFilter = when (filter) {
                CatalogFilter.ALL -> true
                CatalogFilter.STREAMING -> spec.trueStreaming
                CatalogFilter.MULTILINGUAL -> spec.multilingual
                CatalogFilter.INSTALLED -> st is ModelInstallState.Installed
            }
            val q = search.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                spec.name.lowercase().contains(q) ||
                spec.engineLabel.lowercase().contains(q) ||
                spec.languagesLabel.lowercase().contains(q)
            matchesFilter && matchesQuery
        }.let { list ->
            when (sort) {
                CatalogSort.RECOMMENDED -> list.sortedWith(
                    compareByDescending<LocalModelSpec> { it.id == selectedModelId }
                        .thenByDescending { installStates[it.id] is ModelInstallState.Installed }
                        .thenByDescending { it.isRecommended }
                        .thenByDescending { it.trueStreaming }
                        .thenByDescending { it.accuracyRating },
                )
                CatalogSort.SPEED -> list.sortedByDescending { it.speedRating }
                CatalogSort.ACCURACY -> list.sortedByDescending { it.accuracyRating }
                CatalogSort.SIZE -> list.sortedBy { it.sizeBytes }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.92f)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Local On-Device STT Catalog",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.ink,
                )
                Text(
                    text = catalogStatusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.graphite,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close catalog", tint = palette.graphite)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search Kroko, Moonshine, Zipformer, Whisper, Parakeet...") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onRefreshCatalog,
                enabled = !isRefreshingCatalog,
                shape = RoundedCornerShape(10.dp),
            ) {
                if (isRefreshingCatalog) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh remote models", modifier = Modifier.size(18.dp))
                }
                Text(" Refresh")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CatalogFilter.entries.forEach { item ->
                val selected = filter == item
                Surface(
                    modifier = Modifier.clickable { filter = item },
                    color = if (selected) palette.indigo else palette.canvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) palette.indigo else palette.hairline),
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (selected) palette.sheet else palette.ink,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            CatalogSort.entries.forEach { item ->
                val selected = sort == item
                Surface(
                    modifier = Modifier.clickable { sort = item },
                    color = if (selected) palette.ritualTint else palette.sheet,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) palette.ritualTeal else palette.hairline),
                ) {
                    Text(
                        text = "Sort: ${item.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) palette.ritualTeal else palette.graphite,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = palette.hairline)
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filtered, key = { it.id }) { spec ->
                val state = installStates[spec.id] ?: ModelInstallState.NotInstalled
                val isActive = spec.id == selectedModelId && state is ModelInstallState.Installed

                Surface(
                    color = if (isActive) palette.ritualTint.copy(alpha = 0.5f) else palette.canvas,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isActive) palette.ritualTeal else palette.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // 1. Model Name & Engine
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = spec.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.ink,
                                )
                                Text(
                                    text = spec.engineLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.indigo,
                                )
                            }
                            if (isActive) {
                                Surface(color = palette.ritualTeal, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.sheet,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        // 2-6 Metadata Pills
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MetaBadge(
                                label = "Speed ${spec.speedRating}/10",
                                accent = palette.ink,
                                bg = palette.sheet,
                            )
                            MetaBadge(
                                label = "Accuracy ${spec.accuracyRating}/10",
                                accent = palette.ink,
                                bg = palette.sheet,
                            )
                            MetaBadge(
                                label = if (spec.trueStreaming) "True Streaming: Yes" else "True Streaming: No",
                                accent = if (spec.trueStreaming) palette.ritualTeal else palette.graphite,
                                bg = if (spec.trueStreaming) palette.ritualTint else palette.inset,
                            )
                            MetaBadge(
                                label = "Size: ${spec.displaySizeLabel}",
                                accent = palette.ink,
                                bg = palette.sheet,
                            )
                            MetaBadge(
                                label = if (spec.multilingual) "Multilingual: Yes" else "Multilingual: No",
                                accent = if (spec.multilingual) palette.indigo else palette.graphite,
                                bg = palette.sheet,
                            )
                        }

                        // Detailed speed, accuracy, languages & runtime notes
                        Text(
                            text = "Languages: ${spec.languagesLabel} · ${spec.speedNote} · ${spec.accuracyNote}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.graphite,
                        )
                        Text(
                            text = "Runtime: ${spec.quantizationRuntime}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.graphite,
                        )

                        // 7. Install Status & Actions
                        when (state) {
                            is ModelInstallState.Downloading -> {
                                LinearProgressIndicator(
                                    progress = { state.progressFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = palette.indigo,
                                    trackColor = palette.inset,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Downloading ${(state.progressFraction * 100).toInt()}% · ${state.statusText}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.indigo,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedButton(onClick = { onCancelDownload(spec.id) }) {
                                        Text("Cancel")
                                    }
                                }
                            }
                            is ModelInstallState.Installed -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (isActive) "Status: Installed & Active" else "Status: Installed on device",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = palette.ritualTeal,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (spec.kind != LocalModelKind.NATIVE_SPEECH_RECOGNIZER) {
                                            IconButton(onClick = { onUninstall(spec) }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete downloaded weights",
                                                    tint = palette.crimsonNote,
                                                )
                                            }
                                        }
                                        if (!isActive) {
                                            Button(
                                                onClick = { onSelectActive(spec.id) },
                                                colors = ButtonDefaults.buttonColors(containerColor = palette.ritualTeal),
                                                shape = RoundedCornerShape(8.dp),
                                            ) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Text(" Use Active")
                                            }
                                        }
                                    }
                                }
                            }
                            is ModelInstallState.Failed -> {
                                Text(
                                    text = "Download failed: ${state.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.crimsonNote,
                                )
                                Button(
                                    onClick = { onDownload(spec) },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(" Retry Download (${spec.displaySizeLabel})")
                                }
                            }
                            ModelInstallState.NotInstalled -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Status: Not Installed (on-demand download)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.graphite,
                                    )
                                    Button(
                                        onClick = { onDownload(spec) },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(" Download (${spec.displaySizeLabel})")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaBadge(
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color,
) {
    val palette = ScatterColors.palette
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, palette.hairline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}
