package com.scattermaster.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scattermaster.app.analytics.TimeAnalyticsEngine
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.AnalyticsTimeScope
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.ui.components.bucketBadgeColors
import com.scattermaster.app.ui.theme.MdSpacing
import com.scattermaster.app.ui.theme.ScatterColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyticsScreen(
    captures: List<CaptureWithTrace>,
    synthesisReport: AiSynthesisReport?,
    isSynthesizing: Boolean,
    onRunSynthesis: () -> Unit,
) {
    val tokens = ScatterColors.tokens
    var scope by remember { mutableStateOf(AnalyticsTimeScope.ALL_TIME) }
    val analytics = remember(captures, scope) {
        TimeAnalyticsEngine.summarizeWithTraces(captures, scope)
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Thought Analytics",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AnalyticsTimeScope.entries.forEach { opt ->
                        FilterChip(
                            selected = scope == opt,
                            onClick = { scope = opt },
                            label = { Text(opt.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }
        }

        // KPI Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsStatCard(
                        label = "Total Thoughts",
                        value = "${analytics.totalCaptures}",
                        sub = "${analytics.activeDaysCount} active days",
                        modifier = Modifier.weight(1f),
                    )
                    AnalyticsStatCard(
                        label = "Longest Streak",
                        value = "${analytics.longestStreakDays}d",
                        sub = analytics.topBucket?.displayName ?: "No top category",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalyticsStatCard(
                        label = "Peak Window",
                        value = analytics.peakHour?.let { "%02d:00".format(it) } ?: "—",
                        sub = analytics.peakTimeBlock?.label ?: "No peak yet",
                        modifier = Modifier.weight(1f),
                    )
                    val aiPct = if (analytics.totalCaptures > 0) (analytics.aiAnalyzedCount * 100) / analytics.totalCaptures else 0
                    AnalyticsStatCard(
                        label = "Voice & AI",
                        value = "${analytics.voiceCaptures} voice",
                        sub = "$aiPct% AI-analyzed · ${analytics.mediaCaptures} media",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Category Distribution Card
        item {
            Card(
                shape = RoundedCornerShape(tokens.cardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Category Distribution", style = MaterialTheme.typography.titleMedium)
                    analytics.bucketStats.forEach { stat ->
                        val (bg, fg) = bucketBadgeColors(stat.bucket)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stat.bucket.displayName,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                )
                                Text(
                                    text = "${stat.count} (${(stat.fraction * 100).toInt()}%)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { stat.fraction.coerceIn(0f, 1f) },
                                color = fg,
                                trackColor = bg.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                        }
                    }
                }
            }
        }

        // 14-Day Capture Velocity Chart
        item {
            Card(
                shape = RoundedCornerShape(tokens.cardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("14-Day Capture Activity", style = MaterialTheme.typography.titleMedium)
                    }
                    val maxDaily = (analytics.dailyTrend.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
                    Canvas(modifier = Modifier.fillMaxWidth().height(92.dp)) {
                        val slot = size.width / analytics.dailyTrend.size.coerceAtLeast(1)
                        val barW = (slot * 0.56f).coerceAtLeast(6f)
                        analytics.dailyTrend.forEachIndexed { idx, day ->
                            val x = idx * slot + (slot - barW) / 2f
                            if (day.count == 0) {
                                drawRoundRect(
                                    color = emptyColor,
                                    topLeft = Offset(x, size.height - 6f),
                                    size = Size(barW, 6f),
                                    cornerRadius = CornerRadius(4f, 4f),
                                )
                            } else {
                                val h = (day.count.toFloat() / maxDaily) * (size.height - 10f)
                                drawRoundRect(
                                    color = primaryColor,
                                    topLeft = Offset(x, size.height - h),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(6f, 6f),
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(analytics.dailyTrend.firstOrNull()?.shortLabel.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("7d ago", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        // 24-Hour Circadian Rhythm Card
        item {
            Card(
                shape = RoundedCornerShape(tokens.cardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                        Text("24-Hour Capture Distribution", style = MaterialTheme.typography.titleMedium)
                    }
                    val maxVal = (analytics.hourlyStats.maxOfOrNull { it.total } ?: 1).coerceAtLeast(1)
                    val ritualColor = MaterialTheme.colorScheme.secondary
                    val rewardColor = MaterialTheme.colorScheme.tertiary
                    val otherColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    val emptyBar = MaterialTheme.colorScheme.surfaceContainerHighest

                    Canvas(modifier = Modifier.fillMaxWidth().height(92.dp)) {
                        val slot = size.width / 24f
                        val barW = (slot * 0.62f).coerceAtLeast(4f)
                        analytics.hourlyStats.forEachIndexed { idx, stat ->
                            val x = idx * slot + (slot - barW) / 2f
                            if (stat.total == 0) {
                                drawRect(color = emptyBar, topLeft = Offset(x, size.height - 4f), size = Size(barW, 4f))
                            } else {
                                val totalH = (stat.total.toFloat() / maxVal) * (size.height - 6f)
                                val rRatio = stat.ritualCount.toFloat() / stat.total
                                val wRatio = stat.rewardCount.toFloat() / stat.total
                                val oRatio = (1f - rRatio - wRatio).coerceAtLeast(0f)
                                val rH = totalH * rRatio
                                val wH = totalH * wRatio
                                val oH = totalH * oRatio
                                var y = size.height
                                if (rH > 0f) {
                                    y -= rH
                                    drawRect(color = ritualColor, topLeft = Offset(x, y), size = Size(barW, rH))
                                }
                                if (wH > 0f) {
                                    y -= wH
                                    drawRect(color = rewardColor, topLeft = Offset(x, y), size = Size(barW, wH))
                                }
                                if (oH > 0f) {
                                    y -= oH
                                    drawRect(color = otherColor, topLeft = Offset(x, y), size = Size(barW, oH))
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("00h", "06h", "12h", "18h", "23h").forEach { lbl ->
                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Source Breakdown & Top Tags
        if (analytics.sourceStats.isNotEmpty() || analytics.topTags.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(tokens.cardRadius),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (analytics.sourceStats.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Text("Capture Sources", style = MaterialTheme.typography.titleSmall)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                analytics.sourceStats.forEach { stat ->
                                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            text = "${stat.source.displayName}: ${stat.count}",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (analytics.topTags.isNotEmpty()) {
                            Text("Top Recurring Tags", style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                analytics.topTags.forEach { t ->
                                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            text = "#${t.tag} (${t.count})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // AI Synthesis Card
        item {
            Card(
                shape = RoundedCornerShape(tokens.cardRadius),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(tokens.cardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("AI Pattern Synthesis", style = MaterialTheme.typography.titleMedium)
                        }
                        Button(onClick = onRunSynthesis, enabled = !isSynthesizing, shape = RoundedCornerShape(10.dp)) {
                            if (isSynthesizing) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Synthesize", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    if (synthesisReport != null) {
                        Text(synthesisReport.headline, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(synthesisReport.timePatternInsight, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        synthesisReport.suggestedActions.forEach { action ->
                            Text("• $action", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        }
                    } else {
                        Text(
                            text = "Tap Synthesize to uncover repeating themes, peak creative hours, and habit opportunities.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsStatCard(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
