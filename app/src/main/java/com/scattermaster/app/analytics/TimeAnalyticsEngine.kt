package com.scattermaster.app.analytics

import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.TimeBlock
import java.time.LocalDate

data class HourBucketStat(
    val hour: Int,
    val ritualCount: Int,
    val rewardCount: Int,
) {
    val total: Int get() = ritualCount + rewardCount
}

data class TimeBlockStat(
    val block: TimeBlock,
    val ritualCount: Int,
    val rewardCount: Int,
) {
    val total: Int get() = ritualCount + rewardCount
}

data class SourceStat(
    val source: CaptureSource,
    val count: Int,
)

data class TimeAnalyticsSummary(
    val totalCaptures: Int,
    val ritualCaptures: Int,
    val rewardCaptures: Int,
    val voiceCaptures: Int,
    val gestureCaptures: Int,
    val syncedToNotebookCount: Int,
    val pendingNotebookCount: Int,
    val activeDaysCount: Int,
    val peakTimeBlock: TimeBlock?,
    val peakHour: Int?,
    val hourlyStats: List<HourBucketStat>,
    val timeBlockStats: List<TimeBlockStat>,
    val sourceStats: List<SourceStat>,
)

object TimeAnalyticsEngine {
    fun summarize(entries: List<CaptureEntry>): TimeAnalyticsSummary {
        val hourly = (0..23).map { hour ->
            val atHour = entries.filter { it.hourOfDay == hour }
            HourBucketStat(
                hour = hour,
                ritualCount = atHour.count { it.bucket == BucketType.DAILY_RITUAL },
                rewardCount = atHour.count { it.bucket == BucketType.MILESTONE_REWARD },
            )
        }

        val blockStats = TimeBlock.entries.map { block ->
            val inBlock = entries.filter { it.timeBlock == block }
            TimeBlockStat(
                block = block,
                ritualCount = inBlock.count { it.bucket == BucketType.DAILY_RITUAL },
                rewardCount = inBlock.count { it.bucket == BucketType.MILESTONE_REWARD },
            )
        }

        val sourceStats = CaptureSource.entries.mapNotNull { source ->
            val count = entries.count { it.source == source }
            if (count > 0) SourceStat(source, count) else null
        }.sortedByDescending { it.count }

        val peakBlock = blockStats.filter { it.total > 0 }.maxByOrNull { it.total }?.block
        val peakHour = hourly.filter { it.total > 0 }.maxByOrNull { it.total }?.hour
        val activeDays = entries.mapNotNull { runCatching { LocalDate.parse(it.localDate) }.getOrNull() }
            .distinct().size

        return TimeAnalyticsSummary(
            totalCaptures = entries.size,
            ritualCaptures = entries.count { it.bucket == BucketType.DAILY_RITUAL },
            rewardCaptures = entries.count { it.bucket == BucketType.MILESTONE_REWARD },
            voiceCaptures = entries.count { it.source.isVoice },
            gestureCaptures = entries.count {
                it.source == CaptureSource.GESTURE_LEFT || it.source == CaptureSource.GESTURE_RIGHT
            },
            syncedToNotebookCount = entries.count { it.syncedToNotebook },
            pendingNotebookCount = entries.count { !it.syncedToNotebook },
            activeDaysCount = activeDays,
            peakTimeBlock = peakBlock,
            peakHour = peakHour,
            hourlyStats = hourly,
            timeBlockStats = blockStats,
            sourceStats = sourceStats,
        )
    }
}
