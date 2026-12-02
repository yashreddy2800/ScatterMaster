package com.scattermaster.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.FloatingBubbleStyle
import com.scattermaster.app.ui.theme.MdSpacing

@Composable
fun BubbleStylePickerSection(
    sizeDp: Float,
    selectedStyle: FloatingBubbleStyle,
    shakeWakeEnabled: Boolean,
    onSizeChange: (Float) -> Unit,
    onStyleSelect: (FloatingBubbleStyle) -> Unit,
    onShakeWakeChange: (Boolean) -> Unit,
    onWakeSnoozedNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var sliderValue by remember(sizeDp) { mutableFloatStateOf(sizeDp.coerceIn(36f, 72f)) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Bubble size: ${sliderValue.toInt()} dp",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
                OutlinedButton(onClick = onWakeSnoozedNow) {
                    Text("Wake Snoozed", style = MaterialTheme.typography.labelSmall)
                }
            }

            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { onSizeChange(sliderValue) },
                valueRange = 36f..72f,
                steps = 11,
            )

            Text(
                text = "Floating Bubble Design (5 styles · drag down to X to snooze 5m)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(MdSpacing.sm),
            ) {
                FloatingBubbleStyle.entries.forEach { style ->
                    val selected = style == selectedStyle
                    Surface(
                        modifier = Modifier
                            .width(136.dp)
                            .heightIn(min = 108.dp)
                            .clickable { onStyleSelect(style) },
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            BubbleMiniPreview(style = style)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Shake Phone to Wake Bubble",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    )
                    Text(
                        text = "Accelerometer listens only during 5-min snooze (0 idle battery)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = shakeWakeEnabled,
                    onCheckedChange = onShakeWakeChange,
                )
            }

            Text(
                text = "Tip: Long-press the bubble anytime to start/stop a Timed \"Hey Notepad\" lock-screen session. Bottom corner pulls are permanently discontinued.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun BubbleMiniPreview(style: FloatingBubbleStyle) {
    Box(
        modifier = Modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (style) {
            FloatingBubbleStyle.ORB_HALO -> {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color(0x403B82F6))
                        .border(1.5.dp, Color(0x9093C5FD), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1E3A8A)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.EditNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
            FloatingBubbleStyle.MINIMAL_RING -> {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC0F172A))
                        .border(2.dp, Color(0xFFE2E8F0), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            FloatingBubbleStyle.EDITORIAL_PILL -> {
                Row(
                    modifier = Modifier
                        .size(width = 48.dp, height = 30.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFBF8F1))
                        .border(1.5.dp, Color(0xFF334155), CircleShape)
                        .padding(horizontal = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFC2410C)),
                    )
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = Color(0xFF1E293B), modifier = Modifier.size(16.dp))
                }
            }
            FloatingBubbleStyle.LIQUID_SQUIRCLE -> {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0F766E))
                        .border(1.5.dp, Color(0xFF99F6E4), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = Color(0xFFF0FDFA), modifier = Modifier.size(20.dp))
                }
            }
            FloatingBubbleStyle.STEALTH_DOT -> {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0x9018181B))
                        .border(1.dp, Color(0x70E4E4E7), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = null, tint = Color(0xCCFAFAFA), modifier = Modifier.size(15.dp))
                }
            }
        }
    }
}
