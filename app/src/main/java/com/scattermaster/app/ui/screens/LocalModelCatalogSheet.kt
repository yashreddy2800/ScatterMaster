package com.scattermaster.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scattermaster.app.stt.LocalModelKind
import com.scattermaster.app.stt.LocalModelSpec
import com.scattermaster.app.stt.ModelInstallState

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
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(CatalogFilter.ALL) }
    var sort by remember { mutableStateOf(CatalogSort.RECOMMENDED) }
    val listState = rememberLazyListState()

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

    LaunchedEffect(filter, sort, search) {
        listState.scrollToItem(0)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Local On-Device STT Catalog",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = catalogStatusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Close catalog",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                placeholder = { Text("Search Kroko, Moonshine, Zipformer...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                onClick = onRefreshCatalog,
                enabled = !isRefreshingCatalog,
                shape = RoundedCornerShape(12.dp),
            ) {
                if (isRefreshingCatalog) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", modifier = Modifier.size(18.dp))
                }
                Text(" Refresh", maxLines = 1, softWrap = false)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogFilter.entries.forEach { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = { filter = item },
                    label = { Text(item.label, maxLines = 1, softWrap = false) },
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            CatalogSort.entries.forEach { item ->
                FilterChip(
                    selected = sort == item,
                    onClick = { sort = item },
                    label = { Text("Sort: ${item.label}", maxLines = 1, softWrap = false) },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filtered, key = { it.id }) { spec ->
                val state = installStates[spec.id] ?: ModelInstallState.NotInstalled
                val isActive = spec.id == selectedModelId && state is ModelInstallState.Installed

                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = spec.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = spec.engineLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isActive) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondary,
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSecondary,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MetaBadge(
                                label = "Speed ${spec.speedRating}/10",
                                accent = MaterialTheme.colorScheme.onSurface,
                                bg = MaterialTheme.colorScheme.surface,
                            )
                            MetaBadge(
                                label = "Accuracy ${spec.accuracyRating}/10",
                                accent = MaterialTheme.colorScheme.onSurface,
                                bg = MaterialTheme.colorScheme.surface,
                            )
                            MetaBadge(
                                label = if (spec.trueStreaming) "Streaming: Live" else "Streaming: Batch",
                                accent = if (spec.trueStreaming) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                bg = if (spec.trueStreaming) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            MetaBadge(
                                label = spec.displaySizeLabel,
                                accent = MaterialTheme.colorScheme.onSurface,
                                bg = MaterialTheme.colorScheme.surface,
                            )
                            MetaBadge(
                                label = if (spec.multilingual) "Multilingual" else "English",
                                accent = if (spec.multilingual) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                bg = if (spec.multilingual) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            )
                        }

                        Text(
                            text = "${spec.languagesLabel} · ${spec.speedNote} · ${spec.accuracyNote}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Runtime: ${spec.quantizationRuntime}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        when (state) {
                            is ModelInstallState.Downloading -> {
                                LinearProgressIndicator(
                                    progress = { state.progressFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Downloading ${(state.progressFraction * 100).toInt()}% · ${state.statusText}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    OutlinedButton(onClick = { onCancelDownload(spec.id) }) {
                                        Text("Cancel", maxLines = 1, softWrap = false)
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
                                        text = if (isActive) "Installed & Active" else "Installed on device",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (spec.kind != LocalModelKind.NATIVE_SPEECH_RECOGNIZER) {
                                            IconButton(onClick = { onUninstall(spec) }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Delete downloaded weights",
                                                    tint = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                        if (!isActive) {
                                            Button(
                                                onClick = { onSelectActive(spec.id) },
                                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                                                shape = RoundedCornerShape(10.dp),
                                            ) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Text(" Use Active", maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            }
                            is ModelInstallState.Failed -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Failed: ${state.message}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Button(
                                        onClick = { onDownload(spec) },
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(" Retry (${spec.displaySizeLabel})", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                            ModelInstallState.NotInstalled -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Ready for download",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Button(
                                        onClick = { onDownload(spec) },
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(" Download (${spec.displaySizeLabel})", maxLines = 1, softWrap = false)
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
    accent: Color,
    bg: Color,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
