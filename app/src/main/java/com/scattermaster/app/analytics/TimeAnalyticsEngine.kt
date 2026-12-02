package com.scattermaster.app.analytics

import com.scattermaster.app.data.model.AnalyticsTimeScope
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.TimeBlock
import java.time.LocalDate

data class HourBucketStat(
    val hour: Int,
    val totalCount: Int,
    val ritualCount: Int,
    val rewardCount: Int,
    val ideaCount: Int,
    val gratitudeCount: Int,
) {
    val total: Int get() = totalCount
}

data class TimeBlockStat(
    val block: TimeBlock,
    val totalCount: Int,
    val ritualCount: Int,
    val rewardCount: Int,
) {
    val total: Int get() = totalCount
}

data class SourceStat(
    val source: CaptureSource,
    val count: Int,
)

data class BucketBreakdownStat(
    val bucket: BucketType,
    val count: Int,
    val fraction: Float,
)

data class DailyCountStat(
    val dateIso: String,
    val shortLabel: String,
    val count: Int,
)

data class TagCountStat(
    val tag: String,
    val count: Int,
)

data class TimeAnalyticsSummary(
    val totalCaptures: Int,
    val ritualCaptures: Int,
    val rewardCaptures: Int,
    val ideaCaptures: Int,
    val gratitudeCaptures: Int,
    val otherCaptures: Int,
    val voiceCaptures: Int,
    val gestureCaptures: Int,
    val mediaCaptures: Int,
    val aiAnalyzedCount: Int,
    val activeDaysCount: Int,
    val longestStreakDays: Int,
    val peakTimeBlock: TimeBlock?,
    val peakHour: Int?,
    val topBucket: BucketType?,
    val hourlyStats: List<HourBucketStat>,
    val timeBlockStats: List<TimeBlockStat>,
    val sourceStats: List<SourceStat>,
    val bucketStats: List<BucketBreakdownStat>,
    val dailyTrend: List<DailyCountStat>,
    val topTags: List<TagCountStat>,
)

object TimeAnalyticsEngine {

    fun summarize(entries: List<CaptureEntry>): TimeAnalyticsSummary =
        summarizeWithTraces(entries.map { CaptureWithTrace(entry = it, trace = null) }, AnalyticsTimeScope.ALL_TIME)

    fun summarizeWithTraces(
        items: List<CaptureWithTrace>,
        scope: AnalyticsTimeScope = AnalyticsTimeScope.ALL_TIME,
        today: LocalDate = LocalDate.now(),
    ): TimeAnalyticsSummary {
        val scopedItems = filterByScope(items, scope, today)
        val entries = scopedItems.map { it.entry }

        val hourly = (0..23).map { hour ->
            val atHour = entries.filter { it.hourOfDay == hour }
            HourBucketStat(
                hour = hour,
                totalCount = atHour.size,
                ritualCount = atHour.count { it.bucket == BucketType.DAILY_RITUAL },
                rewardCount = atHour.count { it.bucket == BucketType.MILESTONE_REWARD },
                ideaCount = atHour.count { it.bucket == BucketType.HIGH_VALUE_IDEAS },
                gratitudeCount = atHour.count { it.bucket == BucketType.GRATITUDE },
            )
        }

        val blockStats = TimeBlock.entries
            .filter { it != TimeBlock.UNCLASSIFIED }
            .map { block ->
                val inBlock = entries.filter { it.timeBlock == block }
                TimeBlockStat(
                    block = block,
                    totalCount = inBlock.size,
                    ritualCount = inBlock.count { it.bucket == BucketType.DAILY_RITUAL },
                    rewardCount = inBlock.count { it.bucket == BucketType.MILESTONE_REWARD },
                )
            }

        val sourceStats = CaptureSource.entries.mapNotNull { source ->
            val count = entries.count { it.source == source }
            if (count > 0) SourceStat(source, count) else null
        }.sortedByDescending { it.count }

        val denom = entries.size.coerceAtLeast(1).toFloat()
        val bucketStats = BucketType.entries.map { bucket ->
            val count = scopedItems.count { item ->
                val assigned = item.trace?.assignedBuckets.orEmpty()
                item.entry.bucket == bucket || bucket in assigned
            }
            BucketBreakdownStat(bucket, count, (count / denom).coerceIn(0f, 1f))
        }

        val uniqueDates = entries.mapNotNull { runCatching { LocalDate.parse(it.localDate) }.getOrNull() }
            .distinct()
            .sorted()

        val streakDays = computeLongestStreak(uniqueDates)

        val trendDays = (13 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            val iso = d.toString()
            DailyCountStat(
                dateIso = iso,
                shortLabel = "${d.monthValue}/${d.dayOfMonth}",
                count = entries.count { it.localDate == iso },
            )
        }

        val topTags = entries.flatMap { it.tags }
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(8)
            .map { TagCountStat(it.key, it.value) }

        val aiAnalyzedCount = scopedItems.count { item ->
            val engine = item.trace?.engine.orEmpty()
            engine.isNotBlank() && !engine.contains("Pending", ignoreCase = true) && !engine.contains("Fallback", ignoreCase = true)
        }

        val peakBlock = blockStats.filter { it.total > 0 }.maxByOrNull { it.total }?.block
        val peakHour = hourly.filter { it.total > 0 }.maxByOrNull { it.total }?.hour
        val topBucket = bucketStats.filter { it.count > 0 }.maxByOrNull { it.count }?.bucket

        return TimeAnalyticsSummary(
            totalCaptures = entries.size,
            ritualCaptures = entries.count { it.bucket == BucketType.DAILY_RITUAL },
            rewardCaptures = entries.count { it.bucket == BucketType.MILESTONE_REWARD },
            ideaCaptures = entries.count { it.bucket == BucketType.HIGH_VALUE_IDEAS },
            gratitudeCaptures = entries.count { it.bucket == BucketType.GRATITUDE },
            otherCaptures = entries.count { it.bucket == BucketType.OTHERS },
            voiceCaptures = entries.count { it.source.isVoice },
            gestureCaptures = entries.count {
                it.source == CaptureSource.GESTURE_LEFT || it.source == CaptureSource.GESTURE_RIGHT
            },
            mediaCaptures = entries.count {
                it.source == CaptureSource.PHOTO_OCR || it.source == CaptureSource.VIDEO_NOTE
            },
            aiAnalyzedCount = aiAnalyzedCount,
            activeDaysCount = uniqueDates.size,
            longestStreakDays = streakDays,
            peakTimeBlock = peakBlock,
            peakHour = peakHour,
            topBucket = topBucket,
            hourlyStats = hourly,
            timeBlockStats = blockStats,
            sourceStats = sourceStats,
            bucketStats = bucketStats,
            dailyTrend = trendDays,
            topTags = topTags,
        )
    }

    private fun filterByScope(
        items: List<CaptureWithTrace>,
        scope: AnalyticsTimeScope,
        today: LocalDate,
    ): List<CaptureWithTrace> {
        val days = scope.daysBack ?: return items
        val minDate = today.minusDays(days - 1)
        return items.filter { item ->
            val d = runCatching { LocalDate.parse(item.entry.localDate) }.getOrNull() ?: return@filter false
            !d.isBefore(minDate) && !d.isAfter(today)
        }
    }

    private fun computeLongestStreak(sortedDates: List<LocalDate>): Int {
        if (sortedDates.isEmpty()) return 0
        var best = 1
        var run = 1
        for (i in 1 until sortedDates.size) {
            if (sortedDates[i - 1].plusDays(1) == sortedDates[i]) {
                run++
                if (run > best) best = run
            } else {
                run = 1
            }
        }
        return best
    }
}
