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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.scattermaster.app.ui.theme.MdSpacing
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
    val tokens = ScatterColors.tokens
    var showNewRewardSheet by remember { mutableStateOf(false) }

    val readyCount = rewards.count { it.status == RewardStatus.READY_TO_CLAIM }
    val claimedCount = rewards.count { it.status == RewardStatus.CLAIMED }
    val ritualLookup = remember(rituals) { rituals.associateBy { it.id } }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, HH:mm") }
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
        item(key = "rewards_header", contentType = "header") {
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(tokens.cardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Milestone rewards (${rewards.size})",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$readyCount unlocked to claim · $claimedCount claimed",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                        )
                    }
                    Button(
                        onClick = { showNewRewardSheet = true },
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Add", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (rewards.isEmpty()) {
            item(key = "rewards_empty", contentType = "empty") {
                Card(
                    shape = cardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "No milestone rewards defined",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Capture ideas for restorative treats or purchases and tie them to core milestones so they are earned deliberately.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(onClick = { showNewRewardSheet = true }) {
                            Text("Create milestone reward")
                        }
                    }
                }
            }
        } else {
            items(
                items = rewards,
                key = { it.id },
                contentType = { "reward_card" },
            ) { reward ->
                RewardCard(
                    reward = reward,
                    linkedRitualTitle = reward.linkedRitualId?.let { ritualLookup[it]?.title },
                    dateFormatter = dateFormatter,
                    cardShape = cardShape,
                    onIncrementStep = { onIncrementStep(reward) },
                    onClaim = { onClaimReward(reward) },
                    onDelete = { onDeleteReward(reward.id) },
                )
            }
        }
    }

    if (showNewRewardSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewRewardSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
    dateFormatter: DateTimeFormatter,
    cardShape: RoundedCornerShape,
    onIncrementStep: () -> Unit,
    onClaim: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = ScatterColors.tokens
    val (statusBg, statusFg, statusIcon) = when (reward.status) {
        RewardStatus.READY_TO_CLAIM -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Rounded.Redeem,
        )
        RewardStatus.LOCKED -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.Lock,
        )
        RewardStatus.CLAIMED -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Rounded.Verified,
        )
    }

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
                Surface(color = statusBg, shape = RoundedCornerShape(8.dp)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(statusIcon, contentDescription = null, tint = statusFg, modifier = Modifier.size(13.dp))
                        Text(
                            text = reward.status.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = statusFg,
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete reward",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = reward.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Core milestone: ${reward.milestoneTitle}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (linkedRitualTitle != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Auto-advances on ritual: $linkedRitualTitle",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LinearProgressIndicator(
                    progress = { reward.progressFraction },
                    modifier = Modifier
                        .weight(1f)
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (reward.status == RewardStatus.CLAIMED) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Text(
                    text = "${reward.completedSteps}/${reward.targetSteps}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            when (reward.status) {
                RewardStatus.LOCKED -> {
                    FilledTonalButton(onClick = onIncrementStep) {
                        Text("Log milestone step (+1)", style = MaterialTheme.typography.labelMedium)
                    }
                }
                RewardStatus.READY_TO_CLAIM -> {
                    Button(onClick = onClaim) {
                        Text("Claim earned reward", style = MaterialTheme.typography.labelMedium)
                    }
                }
                RewardStatus.CLAIMED -> {
                    val claimedText = reward.claimedAtEpochMs?.let {
                        "Claimed ${dateFormatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))}"
                    } ?: "Claimed"
                    Text(
                        text = claimedText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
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
            color = MaterialTheme.colorScheme.onSurface,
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
            Text("Milestone steps: $targetSteps", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 5, 7).forEach { steps ->
                    FilterChip(
                        selected = targetSteps == steps,
                        onClick = { targetSteps = steps },
                        label = { Text("$steps", style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }

        if (rituals.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Optionally link to a Daily Ritual (auto-advances on check-in):",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = ritual.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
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
            ) {
                Text("Save reward")
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
