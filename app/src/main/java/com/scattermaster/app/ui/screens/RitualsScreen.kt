package com.scattermaster.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
    val palette = ScatterColors.palette
    var showEndOfDayCheckIn by remember { mutableStateOf(false) }
    var showNewRitualDialog by remember { mutableStateOf(false) }

    val activeRituals = remember(rituals) { rituals.filter { it.isActive } }
    val checkInMap = remember(todayCheckIns) { todayCheckIns.associateBy { it.ritualId } }
    val followedCount = activeRituals.count { checkInMap[it.id]?.status == RitualCheckStatus.FOLLOWED }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 96.dp),
    ) {
        item {
            Surface(
                color = palette.sheet,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "1% daily rituals",
                                style = MaterialTheme.typography.headlineSmall,
                                color = palette.ink,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$followedCount of ${activeRituals.size} followed today",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.graphite,
                            )
                        }
                        IconButton(onClick = { showNewRitualDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add ritual", tint = palette.indigo)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { showEndOfDayCheckIn = true },
                        enabled = activeRituals.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.ritualTeal,
                            contentColor = palette.sheet,
                        ),
                        shape = RoundedCornerShape(10.dp),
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
            Spacer(modifier = Modifier.height(14.dp))
        }

        if (rituals.isEmpty()) {
            item {
                Surface(
                    color = palette.sheet,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "No daily rituals yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.ink,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Promote any Daily Ritual thought from your stream, or add a small 1% habit directly.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.graphite,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(onClick = { showNewRitualDialog = true }) {
                            Text("Create daily ritual", color = palette.ritualTeal)
                        }
                    }
                }
            }
        } else {
            items(rituals, key = { it.id }) { ritual ->
                val todayCheck = checkInMap[ritual.id]
                RitualRow(
                    ritual = ritual,
                    todayStatus = todayCheck?.status,
                    todayNote = todayCheck?.reflectionNote.orEmpty(),
                    onQuickCheck = { status -> onRecordCheckIn(ritual, status, todayCheck?.reflectionNote.orEmpty()) },
                    onToggleActive = { onToggleActive(ritual) },
                    onDelete = { onDeleteRitual(ritual.id) },
                )
                HorizontalDivider(color = palette.hairline)
            }
        }
    }

    if (showEndOfDayCheckIn) {
        ModalBottomSheet(
            onDismissRequest = { showEndOfDayCheckIn = false },
            containerColor = palette.sheet,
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
            containerColor = palette.sheet,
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
private fun RitualRow(
    ritual: DailyRitual,
    todayStatus: RitualCheckStatus?,
    todayNote: String,
    onQuickCheck: (RitualCheckStatus) -> Unit,
    onToggleActive: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = ScatterColors.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = palette.ritualTint,
                    shape = RoundedCornerShape(5.dp),
                ) {
                    Text(
                        text = "${ritual.currentStreak}d streak",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.ritualTeal,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                Text(
                    text = ritual.cueWindow,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.graphite,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (ritual.isActive) "Active" else "Paused",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.indigo,
                    modifier = Modifier
                        .clickable(onClick = onToggleActive)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete ritual",
                        tint = palette.graphite.copy(alpha = 0.65f),
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = ritual.title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (ritual.isActive) palette.ink else palette.graphite,
        )
        if (todayNote.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Today's reflection: $todayNote",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.graphite,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RitualCheckStatus.entries.forEach { status ->
                val selected = todayStatus == status
                val accent = when (status) {
                    RitualCheckStatus.FOLLOWED -> palette.ritualTeal
                    RitualCheckStatus.PARTIAL -> palette.rewardBrass
                    RitualCheckStatus.MISSED -> palette.crimsonNote
                }
                Surface(
                    modifier = Modifier.clickable { onQuickCheck(status) },
                    color = if (selected) accent else palette.sheet,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) accent else palette.hairline),
                ) {
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) palette.sheet else palette.graphite,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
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
    val palette = ScatterColors.palette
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
                color = palette.ink,
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Close check-in", tint = palette.graphite)
            }
        }
        Text(
            text = "Confirm how today's 1% practices went. Followed rituals automatically advance linked Milestone Rewards.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.graphite,
        )
        Spacer(modifier = Modifier.height(14.dp))

        rituals.forEach { ritual ->
            val current = selections[ritual.id] ?: RitualCheckStatus.FOLLOWED
            Surface(
                color = palette.canvas,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = ritual.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.ink,
                    )
                    Text(
                        text = ritual.cueWindow,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.graphite,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RitualCheckStatus.entries.forEach { status ->
                            val selected = current == status
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { selections[ritual.id] = status },
                                color = if (selected) palette.ritualTeal else palette.sheet,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (selected) palette.ritualTeal else palette.hairline),
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = status.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) palette.sheet else palette.ink,
                                    )
                                }
                            }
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
            colors = ButtonDefaults.buttonColors(containerColor = palette.indigo),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text("Complete check-in", color = palette.sheet)
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun NewRitualSheet(
    onCreate: (title: String, cue: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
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
            color = palette.ink,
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
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
            Spacer(modifier = Modifier.size(8.dp))
            Button(
                onClick = { onCreate(title, cue) },
                enabled = title.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.ritualTeal),
            ) {
                Text("Save ritual", color = palette.sheet)
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
