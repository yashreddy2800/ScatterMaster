package com.scattermaster.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.BucketWordSpan

/**
 * Returns harmonious `(containerColor, contentColor)` pairs for all 5 AI Judgment categories.
 */
@Composable
fun bucketBadgeColors(bucket: BucketType): Pair<Color, Color> {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return when (bucket) {
        BucketType.DAILY_RITUAL -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        BucketType.MILESTONE_REWARD -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        BucketType.HIGH_VALUE_IDEAS -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        BucketType.GRATITUDE -> if (isDark) {
            Color(0xFF5E1B3A) to Color(0xFFFFD8E7)
        } else {
            Color(0xFFFCE4EC) to Color(0xFF880E4F)
        }
        BucketType.OTHERS -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/**
 * Highlights specific word spans inside an unbroken note paragraph using color-coded
 * category tints so multi-category thoughts never need to be sliced apart.
 */
@Composable
fun rememberHighlightedThought(
    rawText: String,
    spans: List<BucketWordSpan>,
): AnnotatedString {
    if (spans.isEmpty() || rawText.isEmpty()) return AnnotatedString(rawText)

    val styleMap = mapOf(
        BucketType.DAILY_RITUAL to bucketBadgeColors(BucketType.DAILY_RITUAL),
        BucketType.MILESTONE_REWARD to bucketBadgeColors(BucketType.MILESTONE_REWARD),
        BucketType.HIGH_VALUE_IDEAS to bucketBadgeColors(BucketType.HIGH_VALUE_IDEAS),
        BucketType.GRATITUDE to bucketBadgeColors(BucketType.GRATITUDE),
        BucketType.OTHERS to bucketBadgeColors(BucketType.OTHERS),
    )

    val ordered = spans
        .mapNotNull { span ->
            val start = span.startIndex.coerceIn(0, rawText.length)
            val end = span.endIndex.coerceIn(start, rawText.length)
            if (end > start) span.copy(startIndex = start, endIndex = end) else null
        }
        .sortedBy { it.startIndex }

    return buildAnnotatedString {
        var cursor = 0
        for (span in ordered) {
            if (span.startIndex < cursor) continue
            if (span.startIndex > cursor) {
                append(rawText.substring(cursor, span.startIndex))
            }
            val (bg, fg) = styleMap[span.bucket] ?: (Color.Transparent to Color.Unspecified)
            withStyle(
                SpanStyle(
                    background = bg.copy(alpha = 0.72f),
                    color = fg,
                    fontWeight = FontWeight.SemiBold,
                ),
            ) {
                append(rawText.substring(span.startIndex, span.endIndex))
            }
            cursor = span.endIndex
        }
        if (cursor < rawText.length) {
            append(rawText.substring(cursor))
        }
    }
}
