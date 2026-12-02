package com.scattermaster.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.RewardStatus
import com.scattermaster.app.data.model.RitualCheckStatus
import com.scattermaster.app.data.model.TimeBlock
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

@Database(
    entities = [
        CaptureEntryEntity::class,
        ClassificationTraceEntity::class,
        DailyRitualEntity::class,
        RitualCheckInEntity::class,
        MilestoneRewardEntity::class,
        SyncTombstoneEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(ScatterTypeConverters::class)
abstract class ScatterDatabase : RoomDatabase() {
    abstract fun scatterDao(): ScatterDao

    companion object {
        @Volatile
        private var INSTANCE: ScatterDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN deviceOrigin TEXT NOT NULL DEFAULT 'Android'")
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN mediaSummary TEXT")
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN relatedEntryIds TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN mentionedDateCue TEXT")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN dateResolutionSummary TEXT")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN placementSummary TEXT")
                db.execSQL("ALTER TABLE daily_rituals ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE daily_rituals SET updatedAtEpochMs = createdAtEpochMs WHERE updatedAtEpochMs = 0")
                db.execSQL("ALTER TABLE milestone_rewards ADD COLUMN updatedAtEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE milestone_rewards SET updatedAtEpochMs = createdAtEpochMs WHERE updatedAtEpochMs = 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS sync_tombstones (id TEXT NOT NULL PRIMARY KEY, entityType TEXT NOT NULL, deletedAtEpochMs INTEGER NOT NULL)",
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN audioFilePath TEXT")
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN transcriptionEngine TEXT")
            }
        }

        fun getInstance(context: Context): ScatterDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScatterDatabase::class.java,
                    "scattermaster.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
            }

        suspend fun seedIfEmpty(dao: ScatterDao) {
            if (dao.countEntries() > 0) return

            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val today = now.atZone(zone).toLocalDate()
            val yesterday = today.minusDays(1)

            fun instantAt(daysAgo: Long, hour: Int, minute: Int): Long =
                today.minusDays(daysAgo).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

            val ritual1Id = UUID.randomUUID().toString()
            val ritual2Id = UUID.randomUUID().toString()
            val entry1Id = UUID.randomUUID().toString()
            val entry2Id = UUID.randomUUID().toString()
            val entry3Id = UUID.randomUUID().toString()
            val entry4Id = UUID.randomUUID().toString()

            val t1 = instantAt(1, 7, 42)
            val t2 = instantAt(1, 16, 18)
            val t3 = instantAt(0, 8, 15)
            val t4 = instantAt(0, 14, 50)

            dao.insertRitual(
                DailyRitualEntity(
                    id = ritual1Id,
                    title = "10-minute morning walk without headphones",
                    cueWindow = "Right after pouring first water",
                    sourceEntryId = entry1Id,
                    currentStreak = 4,
                    bestStreak = 6,
                    isActive = true,
                    createdAtEpochMs = t1,
                ),
            )
            dao.insertRitual(
                DailyRitualEntity(
                    id = ritual2Id,
                    title = "Two-sentence notebook wind-down before bed",
                    cueWindow = "21:30 lamp-lit desk",
                    sourceEntryId = entry3Id,
                    currentStreak = 2,
                    bestStreak = 5,
                    isActive = true,
                    createdAtEpochMs = t1,
                ),
            )

            dao.upsertCheckIn(
                RitualCheckInEntity(
                    id = UUID.randomUUID().toString(),
                    ritualId = ritual1Id,
                    dateIso = yesterday.toString(),
                    status = RitualCheckStatus.FOLLOWED,
                    reflectionNote = "Noticed two project ideas during the loop around the block.",
                    checkedInAtEpochMs = instantAt(1, 21, 10),
                ),
            )

            dao.insertReward(
                MilestoneRewardEntity(
                    id = UUID.randomUUID().toString(),
                    title = "Single-origin pour-over & quiet hour at neighborhood cafe",
                    milestoneTitle = "Complete 5 consecutive morning scatterfocus walks",
                    targetSteps = 5,
                    completedSteps = 4,
                    linkedRitualId = ritual1Id,
                    status = RewardStatus.LOCKED,
                    sourceEntryId = entry2Id,
                    createdAtEpochMs = t2,
                    unlockedAtEpochMs = null,
                    claimedAtEpochMs = null,
                ),
            )
            dao.insertReward(
                MilestoneRewardEntity(
                    id = UUID.randomUUID().toString(),
                    title = "Japanese brass fountain pen ink refill",
                    milestoneTitle = "Reconcile 7 captured insights into physical notebook",
                    targetSteps = 3,
                    completedSteps = 3,
                    linkedRitualId = null,
                    status = RewardStatus.READY_TO_CLAIM,
                    sourceEntryId = entry4Id,
                    createdAtEpochMs = instantAt(2, 19, 5),
                    unlockedAtEpochMs = now.minus(2, ChronoUnit.HOURS).toEpochMilli(),
                    claimedAtEpochMs = null,
                ),
            )

            val entries = listOf(
                CaptureEntryEntity(
                    id = entry1Id,
                    rawText = "Every morning take a 10-minute walk before checking notifications so scatterfocus ideas surface naturally",
                    createdAtEpochMs = t1,
                    updatedAtEpochMs = t1,
                    localDate = yesterday.toString(),
                    hourOfDay = 7,
                    dayOfWeek = yesterday.dayOfWeek.value,
                    timeBlock = TimeBlock.MORNING,
                    source = CaptureSource.EARBUD,
                    audioDeviceName = "Connected Earbuds",
                    bucket = BucketType.DAILY_RITUAL,
                    tags = listOf("morning", "walk", "clarity"),
                    syncedToNotebook = true,
                    notebookPageRef = "p. 18",
                    promotedRitualId = ritual1Id,
                    promotedRewardId = null,
                ) to ClassificationTraceEntity(
                    id = UUID.randomUUID().toString(),
                    entryId = entry1Id,
                    engine = "On-Device Scatterfocus Heuristic",
                    modelVersion = "rules-v1.2",
                    initialBucket = BucketType.DAILY_RITUAL,
                    finalBucket = BucketType.DAILY_RITUAL,
                    confidence = 0.91f,
                    ritualScore = 0.89f,
                    rewardScore = 0.11f,
                    matchedSignals = listOf(
                        "cadence cue: 'every morning'",
                        "repeatable micro-habit: '10-minute walk'",
                        "boundary trigger: 'before checking'",
                    ),
                    reasoningSummary = "Classified as a Daily Ritual because it pairs a recurring morning cadence ('every morning') with a small, repeatable 1% practice.",
                    latencyMs = 4,
                    classifiedAtEpochMs = t1,
                    wasManuallyOverridden = false,
                    overrideReason = null,
                    overriddenAtEpochMs = null,
                ),
                CaptureEntryEntity(
                    id = entry2Id,
                    rawText = "Reward myself with a slow single-origin pour-over at the corner cafe once I hit a 5-day morning walk streak",
                    createdAtEpochMs = t2,
                    updatedAtEpochMs = t2,
                    localDate = yesterday.toString(),
                    hourOfDay = 16,
                    dayOfWeek = yesterday.dayOfWeek.value,
                    timeBlock = TimeBlock.AFTERNOON,
                    source = CaptureSource.GESTURE_RIGHT,
                    audioDeviceName = null,
                    bucket = BucketType.MILESTONE_REWARD,
                    tags = listOf("coffee", "streak-reward"),
                    syncedToNotebook = true,
                    notebookPageRef = "p. 19",
                    promotedRitualId = null,
                    promotedRewardId = null,
                ) to ClassificationTraceEntity(
                    id = UUID.randomUUID().toString(),
                    entryId = entry2Id,
                    engine = "On-Device Scatterfocus Heuristic",
                    modelVersion = "rules-v1.2",
                    initialBucket = BucketType.MILESTONE_REWARD,
                    finalBucket = BucketType.MILESTONE_REWARD,
                    confidence = 0.94f,
                    ritualScore = 0.14f,
                    rewardScore = 0.93f,
                    matchedSignals = listOf(
                        "explicit reward intent: 'reward myself'",
                        "milestone gate: 'once i hit a 5-day'",
                        "sensory treat noun: 'pour-over'",
                    ),
                    reasoningSummary = "Classified as a Milestone Reward because the treat ('pour-over') is explicitly gated behind completing a multi-day milestone.",
                    latencyMs = 3,
                    classifiedAtEpochMs = t2,
                    wasManuallyOverridden = false,
                    overrideReason = null,
                    overriddenAtEpochMs = null,
                ),
                CaptureEntryEntity(
                    id = entry3Id,
                    rawText = "Write two unedited sentences in the paper notebook at 21:30 before shutting the desk lamp off",
                    createdAtEpochMs = t3,
                    updatedAtEpochMs = t3,
                    localDate = today.toString(),
                    hourOfDay = 8,
                    dayOfWeek = today.dayOfWeek.value,
                    timeBlock = TimeBlock.MORNING,
                    source = CaptureSource.VOICE_WAKE,
                    audioDeviceName = "Phone Mic",
                    bucket = BucketType.DAILY_RITUAL,
                    tags = listOf("notebook", "evening"),
                    syncedToNotebook = false,
                    notebookPageRef = null,
                    promotedRitualId = ritual2Id,
                    promotedRewardId = null,
                ) to ClassificationTraceEntity(
                    id = UUID.randomUUID().toString(),
                    entryId = entry3Id,
                    engine = "On-Device Scatterfocus Heuristic",
                    modelVersion = "rules-v1.2",
                    initialBucket = BucketType.DAILY_RITUAL,
                    finalBucket = BucketType.DAILY_RITUAL,
                    confidence = 0.86f,
                    ritualScore = 0.84f,
                    rewardScore = 0.16f,
                    matchedSignals = listOf(
                        "time-anchored routine: 'at 21:30'",
                        "low-friction scope: 'two unedited sentences'",
                        "wind-down cue: 'before shutting'",
                    ),
                    reasoningSummary = "Classified as a Daily Ritual due to the fixed nightly anchor ('at 21:30') and deliberately tiny, repeatable two-sentence commitment.",
                    latencyMs = 3,
                    classifiedAtEpochMs = t3,
                    wasManuallyOverridden = false,
                    overrideReason = null,
                    overriddenAtEpochMs = null,
                ),
                CaptureEntryEntity(
                    id = entry4Id,
                    rawText = "Pick up a bottle of deep indigo fountain pen ink after finishing the weekly scatterfocus notebook review",
                    createdAtEpochMs = t4,
                    updatedAtEpochMs = t4,
                    localDate = today.toString(),
                    hourOfDay = 14,
                    dayOfWeek = today.dayOfWeek.value,
                    timeBlock = TimeBlock.AFTERNOON,
                    source = CaptureSource.GESTURE_LEFT,
                    audioDeviceName = null,
                    bucket = BucketType.MILESTONE_REWARD,
                    tags = listOf("stationery", "milestone"),
                    syncedToNotebook = false,
                    notebookPageRef = null,
                    promotedRitualId = null,
                    promotedRewardId = null,
                ) to ClassificationTraceEntity(
                    id = UUID.randomUUID().toString(),
                    entryId = entry4Id,
                    engine = "On-Device Scatterfocus Heuristic",
                    modelVersion = "rules-v1.2",
                    initialBucket = BucketType.MILESTONE_REWARD,
                    finalBucket = BucketType.MILESTONE_REWARD,
                    confidence = 0.88f,
                    ritualScore = 0.18f,
                    rewardScore = 0.87f,
                    matchedSignals = listOf(
                        "conditional unlock: 'after finishing'",
                        "milestone noun: 'weekly ... review'",
                        "acquisition reward: 'pick up a bottle'",
                    ),
                    reasoningSummary = "Classified as a Milestone Reward because acquiring the ink bottle is earned only after completing the weekly notebook review.",
                    latencyMs = 4,
                    classifiedAtEpochMs = t4,
                    wasManuallyOverridden = false,
                    overrideReason = null,
                    overriddenAtEpochMs = null,
                ),
            )

            entries.forEach { (entry, trace) ->
                dao.insertEntryWithTrace(entry, trace)
            }
        }
    }
}
