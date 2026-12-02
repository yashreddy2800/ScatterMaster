package com.scattermaster.app.sync

import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.ClassificationTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.RitualCheckIn
import kotlinx.serialization.Serializable

@Serializable
data class SyncTombstone(
    val id: String,
    val entityType: String,
    val deletedAtEpochMs: Long,
)

@Serializable
data class SyncEnvelope(
    val schemaVersion: Int = 1,
    val syncedAtEpochMs: Long,
    val originDevice: String,
    val entries: List<CaptureEntry> = emptyList(),
    val traces: List<ClassificationTrace> = emptyList(),
    val rituals: List<DailyRitual> = emptyList(),
    val checkIns: List<RitualCheckIn> = emptyList(),
    val rewards: List<MilestoneReward> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
)

object ScatterSyncEngine {

    /**
     * Deterministic Last-Write-Wins + Tombstone merge shared identically between Android and macOS.
     */
    fun merge(local: SyncEnvelope, remote: SyncEnvelope, deviceName: String): SyncEnvelope {
        val mergedTombstones = (local.tombstones + remote.tombstones)
            .groupBy { it.id }
            .mapValues { (_, list) -> list.maxBy { it.deletedAtEpochMs } }

        val mergedEntries = (local.entries + remote.entries)
            .groupBy { it.id }
            .mapNotNull { (id, candidates) ->
                val latest = candidates.maxBy { it.updatedAtEpochMs }
                val deletedAt = mergedTombstones[id]?.deletedAtEpochMs ?: -1L
                if (deletedAt > latest.updatedAtEpochMs) null else latest
            }
            .sortedByDescending { it.createdAtEpochMs }

        val liveEntryIds = mergedEntries.map { it.id }.toSet()

        val mergedTraces = (local.traces + remote.traces)
            .filter { it.entryId in liveEntryIds }
            .groupBy { it.entryId }
            .mapValues { (_, list) ->
                list.maxBy { maxOf(it.classifiedAtEpochMs, it.overriddenAtEpochMs ?: 0L) }
            }
            .values
            .toList()

        val mergedRituals = (local.rituals + remote.rituals)
            .groupBy { it.id }
            .mapNotNull { (id, candidates) ->
                val latest = candidates.maxBy { it.updatedAtEpochMs }
                val deletedAt = mergedTombstones[id]?.deletedAtEpochMs ?: -1L
                if (deletedAt > latest.updatedAtEpochMs) null else latest
            }

        val liveRitualIds = mergedRituals.map { it.id }.toSet()

        val mergedCheckIns = (local.checkIns + remote.checkIns)
            .filter { it.ritualId in liveRitualIds }
            .groupBy { "${it.ritualId}::${it.dateIso}" }
            .mapValues { (_, list) -> list.maxBy { it.checkedInAtEpochMs } }
            .values
            .toList()

        val mergedRewards = (local.rewards + remote.rewards)
            .groupBy { it.id }
            .mapNotNull { (id, candidates) ->
                val latest = candidates.maxBy { it.updatedAtEpochMs }
                val deletedAt = mergedTombstones[id]?.deletedAtEpochMs ?: -1L
                if (deletedAt > latest.updatedAtEpochMs) null else latest
            }

        return SyncEnvelope(
            schemaVersion = 1,
            syncedAtEpochMs = System.currentTimeMillis(),
            originDevice = deviceName,
            entries = mergedEntries,
            traces = mergedTraces,
            rituals = mergedRituals,
            checkIns = mergedCheckIns,
            rewards = mergedRewards,
            tombstones = mergedTombstones.values.toList(),
        )
    }
}
