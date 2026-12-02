package com.scattermaster.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.scattermaster.app.data.model.BucketType
import kotlinx.coroutines.flow.Flow

@Dao
interface ScatterDao {

    @Transaction
    @Query("SELECT * FROM capture_entries ORDER BY createdAtEpochMs DESC")
    fun observeCapturesWithTrace(): Flow<List<CaptureWithTraceRow>>

    @Transaction
    @Query("SELECT * FROM capture_entries ORDER BY createdAtEpochMs DESC")
    suspend fun getAllCapturesWithTrace(): List<CaptureWithTraceRow>

    @Transaction
    @Query("SELECT * FROM capture_entries WHERE id = :entryId")
    suspend fun getCaptureWithTrace(entryId: String): CaptureWithTraceRow?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: CaptureEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrace(trace: ClassificationTraceEntity)

    @Transaction
    suspend fun insertEntryWithTrace(
        entry: CaptureEntryEntity,
        trace: ClassificationTraceEntity,
    ) {
        insertEntry(entry)
        insertTrace(trace)
    }

    @Update
    suspend fun updateEntry(entry: CaptureEntryEntity)

    @Update
    suspend fun updateTrace(trace: ClassificationTraceEntity)

    @Query("UPDATE capture_entries SET bucket = :bucket, updatedAtEpochMs = :updatedAt WHERE id = :entryId")
    suspend fun updateEntryBucket(entryId: String, bucket: BucketType, updatedAt: Long)

    @Query(
        "UPDATE capture_entries SET syncedToNotebook = :synced, notebookPageRef = :pageRef, updatedAtEpochMs = :updatedAt WHERE id = :entryId",
    )
    suspend fun updateNotebookSync(
        entryId: String,
        synced: Boolean,
        pageRef: String?,
        updatedAt: Long,
    )

    @Query("DELETE FROM capture_entries WHERE id = :entryId")
    suspend fun deleteEntry(entryId: String)

    @Query("SELECT * FROM daily_rituals ORDER BY isActive DESC, currentStreak DESC, createdAtEpochMs DESC")
    fun observeRituals(): Flow<List<DailyRitualEntity>>

    @Query("SELECT * FROM daily_rituals")
    suspend fun getAllRituals(): List<DailyRitualEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRitual(ritual: DailyRitualEntity)

    @Update
    suspend fun updateRitual(ritual: DailyRitualEntity)

    @Query("DELETE FROM daily_rituals WHERE id = :ritualId")
    suspend fun deleteRitual(ritualId: String)

    @Query("SELECT * FROM ritual_check_ins ORDER BY checkedInAtEpochMs DESC")
    fun observeAllCheckIns(): Flow<List<RitualCheckInEntity>>

    @Query("SELECT * FROM ritual_check_ins")
    suspend fun getAllCheckIns(): List<RitualCheckInEntity>

    @Query("SELECT * FROM ritual_check_ins WHERE dateIso = :dateIso")
    fun observeCheckInsForDate(dateIso: String): Flow<List<RitualCheckInEntity>>

    @Query("SELECT * FROM ritual_check_ins WHERE ritualId = :ritualId ORDER BY dateIso DESC")
    suspend fun getCheckInsForRitual(ritualId: String): List<RitualCheckInEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckIn(checkIn: RitualCheckInEntity)

    @Query("SELECT * FROM milestone_rewards ORDER BY CASE status WHEN 'READY_TO_CLAIM' THEN 0 WHEN 'LOCKED' THEN 1 ELSE 2 END, createdAtEpochMs DESC")
    fun observeRewards(): Flow<List<MilestoneRewardEntity>>

    @Query("SELECT * FROM milestone_rewards")
    suspend fun getAllRewards(): List<MilestoneRewardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReward(reward: MilestoneRewardEntity)

    @Update
    suspend fun updateReward(reward: MilestoneRewardEntity)

    @Query("DELETE FROM milestone_rewards WHERE id = :rewardId")
    suspend fun deleteReward(rewardId: String)

    @Query("SELECT * FROM sync_tombstones")
    suspend fun getAllTombstones(): List<SyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTombstone(tombstone: SyncTombstoneEntity)

    @Query("SELECT COUNT(*) FROM capture_entries")
    suspend fun countEntries(): Int

    @Transaction
    @Query("SELECT * FROM capture_entries WHERE rewordPending = 1 ORDER BY createdAtEpochMs ASC")
    suspend fun getPendingRewordCaptures(): List<CaptureWithTraceRow>

    @Query("UPDATE capture_entries SET rawText = :rawText, rewordPending = :rewordPending, updatedAtEpochMs = :updatedAt WHERE id = :entryId")
    suspend fun updateRewordedEntryText(
        entryId: String,
        rawText: String,
        rewordPending: Boolean,
        updatedAt: Long,
    )
}
