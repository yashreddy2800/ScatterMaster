package com.scattermaster.app

import com.scattermaster.app.ai.OnDeviceHeuristicClassifier
import com.scattermaster.app.data.model.BucketType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThoughtClassifierTest {

    private val classifier = OnDeviceHeuristicClassifier()

    @Test
    fun `classifies recurring morning micro-habit as Daily Ritual with trace signals`() {
        val result = classifier.classify(
            "Every morning take a 10-minute walk without phone before opening laptop",
        )
        assertEquals(BucketType.DAILY_RITUAL, result.bucket)
        assertTrue(result.ritualScore > result.rewardScore)
        assertTrue(result.matchedSignals.isNotEmpty())
        assertTrue(result.reasoningSummary.contains("Daily Ritual"))
        assertTrue(result.confidence in 0.5f..1.0f)
    }

    @Test
    fun `classifies milestone-gated treat as Milestone Reward with trace signals`() {
        val result = classifier.classify(
            "Reward myself with a slow pour-over coffee after finishing the Q4 architecture draft",
        )
        assertEquals(BucketType.MILESTONE_REWARD, result.bucket)
        assertTrue(result.rewardScore > result.ritualScore)
        assertTrue(result.matchedSignals.any { it.contains("reward") || it.contains("milestone") })
        assertTrue(result.reasoningSummary.contains("Milestone Reward"))
    }

    @Test
    fun `distinguishes waking habit cue from milestone completion gate`() {
        val wakingHabit = classifier.classify("After waking up stretch for 5 minutes and hydrate daily")
        val milestoneTreat = classifier.classify("Once I hit a 7-day streak buy that vinyl record")

        assertEquals(BucketType.DAILY_RITUAL, wakingHabit.bucket)
        assertEquals(BucketType.MILESTONE_REWARD, milestoneTreat.bucket)
    }
}
