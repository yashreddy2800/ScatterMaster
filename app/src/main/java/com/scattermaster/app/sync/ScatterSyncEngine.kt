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
data class SyncedUserSettings(
    val updatedAtEpochMs: Long = 0L,
    val themePreference: String = "SYSTEM",
    val designPreset: String = "MATERIAL_YOU",
    val defaultNotebookPage: String = "",
    val wakePhrase: String = "hey notepad, hey notebook",
    val stopPhrase: String = "stop notepad, stop notebook",
    val rewordingEnabled: Boolean = true,
    val rewordingCustomPrompt: String = "",
    val autoSaveHandsFreeEnabled: Boolean = true,
    val aiDetectedProvider: String = "UNKNOWN",
    val aiSelectedModel: String = "",
    val aiAvailableModels: List<String> = emptyList(),
    val aiVerified: Boolean = false,
    val aiApiKeys: List<String> = emptyList(),
    val transcriptionApiKeys: List<String> = emptyList(),
    val visionApiKeys: List<String> = emptyList(),
    val decisionPromptTemplate: String = "",
    val dailyRitualDefinition: String = "",
    val milestoneRewardDefinition: String = "",
    val highValueIdeasDefinition: String = "",
    val gratitudeDefinition: String = "",
    val othersDefinition: String = "",
)

@Serializable
data class SyncEnvelope(
    val schemaVersion: Int = 2,
    val syncedAtEpochMs: Long,
    val originDevice: String,
    val entries: List<CaptureEntry> = emptyList(),
    val traces: List<ClassificationTrace> = emptyList(),
    val rituals: List<DailyRitual> = emptyList(),
    val checkIns: List<RitualCheckIn> = emptyList(),
    val rewards: List<MilestoneReward> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    val syncedSettings: SyncedUserSettings? = null,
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

        val mergedSettings = mergeSettings(local.syncedSettings, remote.syncedSettings)

        return SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = System.currentTimeMillis(),
            originDevice = deviceName,
            entries = mergedEntries,
            traces = mergedTraces,
            rituals = mergedRituals,
            checkIns = mergedCheckIns,
            rewards = mergedRewards,
            tombstones = mergedTombstones.values.toList(),
            syncedSettings = mergedSettings,
        )
    }

    private fun mergeSettings(
        local: SyncedUserSettings?,
        remote: SyncedUserSettings?,
    ): SyncedUserSettings? {
        if (local == null) return remote
        if (remote == null) return local
        val (winner, loser) = if (remote.updatedAtEpochMs > local.updatedAtEpochMs) {
            remote to local
        } else {
            local to remote
        }
        val preservedAiKeys = (winner.aiApiKeys + loser.aiApiKeys)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val preservedVisionKeys = (winner.visionApiKeys + loser.visionApiKeys)
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val preservedSttKeys = local.transcriptionApiKeys.ifEmpty { loser.transcriptionApiKeys }
        val preservedAiVerified = winner.aiVerified || (preservedAiKeys.isNotEmpty() && loser.aiVerified)
        val preservedModel = winner.aiSelectedModel.ifBlank { loser.aiSelectedModel }
        val preservedProvider = if (winner.aiDetectedProvider == "UNKNOWN") loser.aiDetectedProvider else winner.aiDetectedProvider
        val preservedModelsList = winner.aiAvailableModels.ifEmpty { loser.aiAvailableModels }
        return winner.copy(
            aiApiKeys = preservedAiKeys,
            visionApiKeys = preservedVisionKeys,
            transcriptionApiKeys = preservedSttKeys,
            aiVerified = preservedAiVerified,
            aiSelectedModel = preservedModel,
            aiDetectedProvider = preservedProvider,
            aiAvailableModels = preservedModelsList,
        )
    }
}
