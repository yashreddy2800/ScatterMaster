package com.scattermaster.app.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.data.model.RitualCheckStatus
import com.scattermaster.app.ui.theme.MdSpacing
import com.scattermaster.app.ui.theme.ScatterColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RitualsScreen(
    rituals: List<DailyRitual>,
    todayCheckIns: List<RitualCheckIn>,
    onCreateRitual: (title: String, cueWindow: String) -> Unit,
    onToggleActive: (DailyRitual) -> Unit,
    onDeleteRitual: (String) -> Unit,
    onRecordCheckIn: (DailyRitual, RitualCheckStatus, String) -> Unit,
) {
    val tokens = ScatterColors.tokens
    var showEndOfDayCheckIn by remember { mutableStateOf(false) }
    var showNewRitualDialog by remember { mutableStateOf(false) }

    val activeRituals = remember(rituals) { rituals.filter { it.isActive } }
    val checkInMap = remember(todayCheckIns) { todayCheckIns.associateBy { it.ritualId } }
    val followedCount = activeRituals.count { checkInMap[it.id]?.status == RitualCheckStatus.FOLLOWED }
    val cardShape = RoundedCornerShape(tokens.cardRadius)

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
        item(key = "rituals_header", contentType = "header") {
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "1% daily rituals (${rituals.size})",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$followedCount of ${activeRituals.size} followed today",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            )
                        }
                        FilledTonalButton(onClick = { showNewRitualDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Add")
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { showEndOfDayCheckIn = true },
                        enabled = activeRituals.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NightsStay,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Start end-of-day check-in")
                    }
                }
            }
        }

        if (rituals.isEmpty()) {
            item(key = "rituals_empty", contentType = "empty") {
                Card(
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "No daily rituals yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Promote any Daily Ritual thought from your stream, or add a small 1% habit directly.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(onClick = { showNewRitualDialog = true }) {
                            Text("Create daily ritual")
                        }
                    }
                }
            }
        } else {
            items(
                items = rituals,
                key = { it.id },
                contentType = { "ritual_card" },
            ) { ritual ->
                val todayCheck = checkInMap[ritual.id]
                RitualCard(
                    ritual = ritual,
                    todayStatus = todayCheck?.status,
                    todayNote = todayCheck?.reflectionNote.orEmpty(),
                    cardShape = cardShape,
                    onQuickCheck = { status -> onRecordCheckIn(ritual, status, todayCheck?.reflectionNote.orEmpty()) },
                    onToggleActive = { onToggleActive(ritual) },
                    onDelete = { onDeleteRitual(ritual.id) },
                )
            }
        }
    }

    if (showEndOfDayCheckIn) {
        ModalBottomSheet(
            onDismissRequest = { showEndOfDayCheckIn = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            EndOfDayCheckInSheet(
                rituals = activeRituals,
                existingCheckIns = checkInMap,
                onSaveAll = { selections, notes ->
                    activeRituals.forEach { ritual ->
                        val status = selections[ritual.id] ?: RitualCheckStatus.FOLLOWED
                        val note = notes[ritual.id].orEmpty()
                        onRecordCheckIn(ritual, status, note)
                    }
                    showEndOfDayCheckIn = false
                },
                onDismiss = { showEndOfDayCheckIn = false },
            )
        }
    }

    if (showNewRitualDialog) {
        ModalBottomSheet(
            onDismissRequest = { showNewRitualDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            NewRitualSheet(
                onCreate = { title, cue ->
                    onCreateRitual(title, cue)
                    showNewRitualDialog = false
                },
                onDismiss = { showNewRitualDialog = false },
            )
        }
    }
}

@Composable
private fun RitualCard(
    ritual: DailyRitual,
    todayStatus: RitualCheckStatus?,
    todayNote: String,
    cardShape: RoundedCornerShape,
    onQuickCheck: (RitualCheckStatus) -> Unit,
    onToggleActive: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = ScatterColors.tokens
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "${ritual.currentStreak}d streak",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Text(
                        text = ritual.cueWindow,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onToggleActive,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (ritual.isActive) "Active" else "Paused",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ritual",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = ritual.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (ritual.isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (todayNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Reflection: $todayNote",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                RitualCheckStatus.entries.forEachIndexed { idx, status ->
                    SegmentedButton(
                        selected = todayStatus == status,
                        onClick = { onQuickCheck(status) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = RitualCheckStatus.entries.size,
                        ),
                        label = { Text(status.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EndOfDayCheckInSheet(
    rituals: List<DailyRitual>,
    existingCheckIns: Map<String, RitualCheckIn>,
    onSaveAll: (Map<String, RitualCheckStatus>, Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selections = remember(rituals) {
        mutableStateMapOf<String, RitualCheckStatus>().apply {
            rituals.forEach { r ->
                this[r.id] = existingCheckIns[r.id]?.status ?: RitualCheckStatus.FOLLOWED
            }
        }
    }
    val notes = remember(rituals) {
        mutableStateMapOf<String, String>().apply {
            rituals.forEach { r ->
                this[r.id] = existingCheckIns[r.id]?.reflectionNote.orEmpty()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "End-of-day ritual review",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close check-in")
            }
        }
        Text(
            text = "Confirm today's 1% practices. Followed rituals automatically advance linked Milestone Rewards.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(14.dp))

        rituals.forEach { ritual ->
            val current = selections[ritual.id] ?: RitualCheckStatus.FOLLOWED
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = ritual.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ritual.cueWindow,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RitualCheckStatus.entries.forEach { status ->
                            FilterChip(
                                selected = current == status,
                                onClick = { selections[ritual.id] = status },
                                label = { Text(status.label, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = notes[ritual.id].orEmpty(),
                        onValueChange = { notes[ritual.id] = it },
                        placeholder = { Text("Optional 1-line reflection") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Button(
            onClick = { onSaveAll(selections, notes) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text("Complete check-in")
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun NewRitualSheet(
    onCreate: (title: String, cue: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var cue by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = "New 1% daily ritual",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Daily practice") },
            placeholder = { Text("e.g., 10-min afternoon walk without earbuds") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = cue,
            onValueChange = { cue = it },
            label = { Text("Cue or anchor window") },
            placeholder = { Text("e.g., Right after lunch") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(modifier = Modifier.size(8.dp))
            Button(
                onClick = { onCreate(title, cue) },
                enabled = title.trim().isNotEmpty(),
            ) {
                Text("Save ritual")
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
