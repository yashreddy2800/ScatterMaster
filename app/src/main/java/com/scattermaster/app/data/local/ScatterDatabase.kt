package com.scattermaster.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CaptureEntryEntity::class,
        ClassificationTraceEntity::class,
        DailyRitualEntity::class,
        RitualCheckInEntity::class,
        MilestoneRewardEntity::class,
        SyncTombstoneEntity::class,
    ],
    version = 6,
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

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN crossReferencedEntryIds TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN crossReferenceSummary TEXT")
                // Remove legacy pre-seeded placeholder examples if carried over from <= v1.3.0
                db.execSQL(
                    """
                    DELETE FROM capture_entries WHERE rawText IN (
                        'Every morning take a 10-minute walk before checking notifications so scatterfocus ideas surface naturally',
                        'Reward myself with a slow single-origin pour-over at the corner cafe once I hit a 5-day morning walk streak',
                        'Write two unedited sentences in the paper notebook at 21:30 before shutting the desk lamp off',
                        'Pick up a bottle of deep indigo fountain pen ink after finishing the weekly scatterfocus notebook review'
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    DELETE FROM daily_rituals WHERE title IN (
                        '10-minute morning walk without headphones',
                        'Two-sentence notebook wind-down before bed'
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    DELETE FROM milestone_rewards WHERE title IN (
                        'Single-origin pour-over & quiet hour at neighborhood cafe',
                        'Japanese brass fountain pen ink refill'
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN rewordPending INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE capture_entries ADD COLUMN rawUnrewordedText TEXT")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN ideaScore REAL NOT NULL DEFAULT 0.0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN gratitudeScore REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN assignedBuckets TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE classification_traces ADD COLUMN bucketSpans TEXT NOT NULL DEFAULT '[]'")
            }
        }

        fun getInstance(context: Context): ScatterDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScatterDatabase::class.java,
                    "scattermaster.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { INSTANCE = it }
            }

        @Suppress("UNUSED_PARAMETER")
        suspend fun seedIfEmpty(dao: ScatterDao) {
            // Deliberately left empty: ScatterMaster never pre-populates placeholder thoughts, rituals, or rewards.
        }
    }
}
