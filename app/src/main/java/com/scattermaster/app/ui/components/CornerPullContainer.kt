package com.scattermaster.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.ui.theme.ScatterColors
import kotlin.math.hypot

/**
 * Wraps screen content with unobtrusive bottom-left and bottom-right corner pull handles.
 * Pulling diagonally inward from either corner toward the screen center pops up the Quick Notepad.
 */
@Composable
fun CornerPullContainer(
    leftEnabled: Boolean,
    rightEnabled: Boolean,
    thresholdDp: Float,
    onCornerTriggered: (CaptureSource) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        content()

        if (leftEnabled) {
            CornerPullHandle(
                isLeft = true,
                thresholdDp = thresholdDp,
                onTriggered = { onCornerTriggered(CaptureSource.GESTURE_LEFT) },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding(),
            )
        }
        if (rightEnabled) {
            CornerPullHandle(
                isLeft = false,
                thresholdDp = thresholdDp,
                onTriggered = { onCornerTriggered(CaptureSource.GESTURE_RIGHT) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun CornerPullHandle(
    isLeft: Boolean,
    thresholdDp: Float,
    onTriggered: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = ScatterColors.palette
    val haptics = LocalHapticFeedback.current
    val thresholdPx = with(LocalDensity.current) { thresholdDp.dp.toPx() }

    var pullProgress by remember { mutableFloatStateOf(0f) }
    var triggeredInGesture by remember { mutableStateOf(false) }
    val animatedProgress by animateFloatAsState(targetValue = pullProgress, label = "cornerPull")

    Box(
        modifier = modifier
            .size(width = 64.dp, height = 64.dp)
            .pointerInput(isLeft, thresholdPx) {
                var dragX = 0f
                var dragY = 0f
                detectDragGestures(
                    onDragStart = {
                        dragX = 0f
                        dragY = 0f
                        triggeredInGesture = false
                        pullProgress = 0.1f
                    },
                    onDragEnd = {
                        pullProgress = 0f
                        triggeredInGesture = false
                    },
                    onDragCancel = {
                        pullProgress = 0f
                        triggeredInGesture = false
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                        val inwardX = if (isLeft) dragX else -dragX
                        val upwardY = -dragY
                        if (inwardX > 0f && upwardY > 0f) {
                            val dist = hypot(inwardX, upwardY)
                            val ratio = (dist / thresholdPx).coerceIn(0f, 1.2f)
                            pullProgress = ratio
                            if (!triggeredInGesture && ratio >= 1.0f) {
                                triggeredInGesture = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTriggered()
                            }
                        } else {
                            pullProgress = 0f
                        }
                    },
                )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeColor = if (animatedProgress > 0.15f) palette.indigo else palette.indigo.copy(alpha = 0.36f)
            val strokeWidth = (2.dp + (2.dp * animatedProgress.coerceAtMost(1f))).toPx()
            val pad = 10.dp.toPx()
            val leg = 16.dp.toPx()

            if (isLeft) {
                val corner = Offset(pad, size.height - pad)
                drawLine(strokeColor, corner, Offset(pad, corner.y - leg), strokeWidth, StrokeCap.Round)
                drawLine(strokeColor, corner, Offset(pad + leg, corner.y), strokeWidth, StrokeCap.Round)
                if (animatedProgress > 0.08f) {
                    val reach = (animatedProgress.coerceAtMost(1f)) * 24.dp.toPx()
                    drawLine(
                        palette.ritualTeal,
                        corner,
                        Offset(corner.x + reach, corner.y - reach),
                        strokeWidth,
                        StrokeCap.Round,
                    )
                }
            } else {
                val corner = Offset(size.width - pad, size.height - pad)
                drawLine(strokeColor, corner, Offset(corner.x, corner.y - leg), strokeWidth, StrokeCap.Round)
                drawLine(strokeColor, corner, Offset(corner.x - leg, corner.y), strokeWidth, StrokeCap.Round)
                if (animatedProgress > 0.08f) {
                    val reach = (animatedProgress.coerceAtMost(1f)) * 24.dp.toPx()
                    drawLine(
                        palette.ritualTeal,
                        corner,
                        Offset(corner.x - reach, corner.y - reach),
                        strokeWidth,
                        StrokeCap.Round,
                    )
                }
            }
        }
    }
}
