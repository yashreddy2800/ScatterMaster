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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Verified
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.RewardStatus
import com.scattermaster.app.ui.theme.ScatterColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RewardsScreen(
    rewards: List<MilestoneReward>,
    rituals: List<DailyRitual>,
    onCreateReward: (title: String, milestoneTitle: String, targetSteps: Int, linkedRitualId: String?) -> Unit,
    onIncrementStep: (MilestoneReward) -> Unit,
    onClaimReward: (MilestoneReward) -> Unit,
    onDeleteReward: (String) -> Unit,
) {
    val palette = ScatterColors.palette
    var showNewRewardSheet by remember { mutableStateOf(false) }

    val readyCount = rewards.count { it.status == RewardStatus.READY_TO_CLAIM }
    val claimedCount = rewards.count { it.status == RewardStatus.CLAIMED }
    val ritualLookup = remember(rituals) { rituals.associateBy { it.id } }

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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Milestone rewards",
                            style = MaterialTheme.typography.headlineSmall,
                            color = palette.ink,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$readyCount unlocked to claim · $claimedCount claimed",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.graphite,
                        )
                    }
                    Button(
                        onClick = { showNewRewardSheet = true },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.rewardBrass),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = palette.sheet,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Add reward", color = palette.sheet, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        if (rewards.isEmpty()) {
            item {
                Surface(
                    color = palette.sheet,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, palette.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "No milestone rewards defined",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.ink,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Capture ideas for restorative treats or purchases and tie them to core milestones so they are earned, never impulsive.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.graphite,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(onClick = { showNewRewardSheet = true }) {
                            Text("Create milestone reward", color = palette.rewardBrass)
                        }
                    }
                }
            }
        } else {
            items(rewards, key = { it.id }) { reward ->
                RewardCard(
                    reward = reward,
                    linkedRitualTitle = reward.linkedRitualId?.let { ritualLookup[it]?.title },
                    onIncrementStep = { onIncrementStep(reward) },
                    onClaim = { onClaimReward(reward) },
                    onDelete = { onDeleteReward(reward.id) },
                )
                HorizontalDivider(color = palette.hairline)
            }
        }
    }

    if (showNewRewardSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewRewardSheet = false },
            containerColor = palette.sheet,
        ) {
            NewRewardSheet(
                rituals = rituals,
                onCreate = { title, milestone, steps, linkedId ->
                    onCreateReward(title, milestone, steps, linkedId)
                    showNewRewardSheet = false
                },
                onDismiss = { showNewRewardSheet = false },
            )
        }
    }
}

@Composable
private fun RewardCard(
    reward: MilestoneReward,
    linkedRitualTitle: String?,
    onIncrementStep: () -> Unit,
    onClaim: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = ScatterColors.palette
    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }

    val (statusColor, statusTint, statusIcon) = when (reward.status) {
        RewardStatus.READY_TO_CLAIM -> Triple(palette.rewardBrass, palette.rewardTint, Icons.Rounded.Redeem)
        RewardStatus.LOCKED -> Triple(palette.graphite, palette.inset, Icons.Rounded.Lock)
        RewardStatus.CLAIMED -> Triple(palette.ritualTeal, palette.ritualTint, Icons.Rounded.Verified)
    }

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
            Surface(
                color = statusTint,
                shape = RoundedCornerShape(6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(13.dp))
                    Text(
                        text = reward.status.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = statusColor,
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete reward",
                    tint = palette.graphite.copy(alpha = 0.65f),
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = reward.title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Core milestone: ${reward.milestoneTitle}",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.graphite,
        )
        if (linkedRitualTitle != null) {
            Text(
                text = "Auto-advances on ritual: $linkedRitualTitle",
                style = MaterialTheme.typography.labelMedium,
                color = palette.ritualTeal,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.inset),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(reward.progressFraction)
                        .fillMaxHeight()
                        .background(
                            if (reward.status == RewardStatus.CLAIMED) palette.ritualTeal else palette.rewardBrass,
                        ),
                )
            }
            Text(
                text = "${reward.completedSteps}/${reward.targetSteps}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.graphite,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        when (reward.status) {
            RewardStatus.LOCKED -> {
                OutlinedButton(
                    onClick = onIncrementStep,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, palette.hairline),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Log milestone step (+1)",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink,
                    )
                }
            }
            RewardStatus.READY_TO_CLAIM -> {
                Button(
                    onClick = onClaim,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.rewardBrass),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Claim earned reward",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.sheet,
                    )
                }
            }
            RewardStatus.CLAIMED -> {
                val claimedText = reward.claimedAtEpochMs?.let {
                    "Claimed ${dateFormatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))}"
                } ?: "Claimed"
                Text(
                    text = claimedText,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.ritualTeal,
                )
            }
        }
    }
}

@Composable
private fun NewRewardSheet(
    rituals: List<DailyRitual>,
    onCreate: (title: String, milestone: String, targetSteps: Int, linkedRitualId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = ScatterColors.palette
    var title by remember { mutableStateOf("") }
    var milestone by remember { mutableStateOf("") }
    var targetSteps by remember { mutableIntStateOf(5) }
    var selectedRitualId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = "New milestone reward",
            style = MaterialTheme.typography.headlineSmall,
            color = palette.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Reward") },
            placeholder = { Text("e.g., Afternoon bookshop visit") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = milestone,
            onValueChange = { milestone = it },
            label = { Text("Core milestone required to unlock") },
            placeholder = { Text("e.g., Ship weekly synthesis notes") },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Milestone steps: $targetSteps", style = MaterialTheme.typography.bodyMedium, color = palette.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 5, 7).forEach { steps ->
                    Surface(
                        modifier = Modifier.clickable { targetSteps = steps },
                        color = if (targetSteps == steps) palette.rewardBrass else palette.canvas,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, palette.hairline),
                    ) {
                        Text(
                            text = "$steps",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (targetSteps == steps) palette.sheet else palette.ink,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        if (rituals.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Optionally link to a Daily Ritual (auto-advances on check-in):",
                style = MaterialTheme.typography.labelMedium,
                color = palette.graphite,
            )
            Spacer(modifier = Modifier.height(6.dp))
            rituals.take(3).forEach { ritual ->
                val selected = selectedRitualId == ritual.id
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clickable {
                            selectedRitualId = if (selected) null else ritual.id
                        },
                    color = if (selected) palette.ritualTint else palette.canvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (selected) palette.ritualTeal else palette.hairline),
                ) {
                    Text(
                        text = ritual.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.ink,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
            Spacer(modifier = Modifier.size(8.dp))
            Button(
                onClick = { onCreate(title, milestone, targetSteps, selectedRitualId) },
                enabled = title.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.rewardBrass),
            ) {
                Text("Save reward", color = palette.sheet)
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
