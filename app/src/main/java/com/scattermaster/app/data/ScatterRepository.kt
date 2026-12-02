package com.scattermaster.app.data

import android.content.Context
import com.scattermaster.app.ai.ClassificationOutcome
import com.scattermaster.app.ai.CrossReferenceContextBuilder
import com.scattermaster.app.ai.DateAndPlacementResolver
import com.scattermaster.app.ai.DatePlacementResult
import com.scattermaster.app.ai.OnDeviceHeuristicClassifier
import com.scattermaster.app.ai.ScatterAiClassifier
import com.scattermaster.app.ai.TranscriptRewordingEngine
import com.scattermaster.app.data.local.CaptureEntryEntity
import com.scattermaster.app.data.local.ClassificationTraceEntity
import com.scattermaster.app.data.local.DailyRitualEntity
import com.scattermaster.app.data.local.MilestoneRewardEntity
import com.scattermaster.app.data.local.RitualCheckInEntity
import com.scattermaster.app.data.local.ScatterDao
import com.scattermaster.app.data.local.ScatterDatabase
import com.scattermaster.app.data.local.SyncTombstoneEntity
import com.scattermaster.app.data.local.toDomain
import com.scattermaster.app.data.local.toEntity
import com.scattermaster.app.data.model.AiSynthesisReport
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.RewardStatus
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.data.model.RitualCheckStatus
import com.scattermaster.app.data.model.TimeBlock
import com.scattermaster.app.data.prefs.AppSettingsStore
import com.scattermaster.app.sync.AutoSyncScheduler
import com.scattermaster.app.sync.RewordRetryWorker
import com.scattermaster.app.sync.SyncEnvelope
import com.scattermaster.app.sync.SyncTombstone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class ScatterRepository(
    private val dao: ScatterDao,
    private val settingsStore: AppSettingsStore,
    private val heuristicClassifier: OnDeviceHeuristicClassifier = OnDeviceHeuristicClassifier(),
    private val aiClassifier: ScatterAiClassifier = ScatterAiClassifier(heuristicFallback = heuristicClassifier),
    private val appContext: Context? = null,
) {

    fun observeCaptures(): Flow<List<CaptureWithTrace>> =
        dao.observeCapturesWithTrace().map { rows -> rows.map { it.toDomain() } }

    fun observeRituals(): Flow<List<DailyRitual>> =
        dao.observeRituals().map { rows -> rows.map { it.toDomain() } }

    fun observeAllCheckIns(): Flow<List<RitualCheckIn>> =
        dao.observeAllCheckIns().map { rows -> rows.map { it.toDomain() } }

    fun observeCheckInsForToday(): Flow<List<RitualCheckIn>> =
        dao.observeCheckInsForDate(LocalDate.now().toString()).map { rows -> rows.map { it.toDomain() } }

    fun observeRewards(): Flow<List<MilestoneReward>> =
        dao.observeRewards().map { rows -> rows.map { it.toDomain() } }

    suspend fun ensureSeeded() {
        ScatterDatabase.seedIfEmpty(dao)
    }

    fun previewClassification(rawText: String): ClassificationOutcome =
        heuristicClassifier.classify(rawText, settingsStore.settings.value)

    suspend fun previewDateAndPlacement(rawText: String): DatePlacementResult {
        val entries = dao.getAllCapturesWithTrace().map { it.entry.toDomain() }
        val rituals = dao.getAllRituals().map { it.toDomain() }
        val rewards = dao.getAllRewards().map { it.toDomain() }
        return DateAndPlacementResolver.resolve(rawText, entries, rituals, rewards)
    }

    data class PendingRewordReport(
        val resolvedCount: Int,
        val remainingPending: Int,
    )

    private val rewordingEngine by lazy { TranscriptRewordingEngine() }

    suspend fun captureThought(
        rawText: String,
        source: CaptureSource,
        audioDeviceName: String? = null,
        bucketOverride: BucketType? = null,
        overrideReason: String? = null,
        capturedAtEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        resolveDatesAndPlacement: Boolean = false,
        mediaSummary: String? = null,
        audioFilePath: String? = null,
        transcriptionEngine: String? = null,
        rewordPending: Boolean = false,
        rawUnrewordedText: String? = null,
        syncedToNotebook: Boolean = false,
        notebookPageRef: String? = null,
        explicitLocalDate: String? = null,
        explicitDayOfWeek: Int? = null,
        unclassifiedTime: Boolean = false,
        extraTags: List<String> = emptyList(),
    ): CaptureWithTrace {
        val cleaned = rawText.trim()
        require(cleaned.isNotEmpty()) { "Captured thought cannot be blank" }

        val settings = settingsStore.settings.value
        val existingEntries = dao.getAllCapturesWithTrace().map { it.entry.toDomain() }
        val existingRituals = dao.getAllRituals().map { it.toDomain() }
        val existingRewards = dao.getAllRewards().map { it.toDomain() }
        val crossContext = CrossReferenceContextBuilder.build(
            rawText = cleaned,
            targetEntryId = null,
            targetTimestampMs = capturedAtEpochMs,
            allEntries = existingEntries,
            rituals = existingRituals,
            rewards = existingRewards,
        )
        val outcome = aiClassifier.classify(
            rawText = cleaned,
            crossContext = crossContext,
            settings = settings,
            appContext = appContext,
        )

        val placement = if (resolveDatesAndPlacement) {
            DateAndPlacementResolver.resolve(cleaned, existingEntries, existingRituals, existingRewards)
        } else {
            null
        }

        val effectiveEpochMs = placement?.resolvedEpochMs ?: capturedAtEpochMs
        val zoned = Instant.ofEpochMilli(effectiveEpochMs).atZone(zoneId)
        val now = System.currentTimeMillis()
        val entryId = UUID.randomUUID().toString()
        val finalBucket = bucketOverride ?: outcome.bucket
        val overridden = bucketOverride != null && bucketOverride != outcome.bucket

        val resolvedLocalDate = explicitLocalDate ?: zoned.toLocalDate().toString()
        val resolvedHour = if (unclassifiedTime) -1 else zoned.hour
        val resolvedDow = explicitDayOfWeek ?: zoned.dayOfWeek.value
        val resolvedTimeBlock = if (unclassifiedTime) TimeBlock.UNCLASSIFIED else TimeBlock.fromHour(zoned.hour)
        val mergedTags = (extraTags + outcome.suggestedTags).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val mergedRelatedIds = ((placement?.relatedEntryIds ?: emptyList()) + outcome.crossReferencedEntryIds).distinct()

        val entryEntity = CaptureEntryEntity(
            id = entryId,
            rawText = cleaned,
            createdAtEpochMs = effectiveEpochMs,
            updatedAtEpochMs = now,
            localDate = resolvedLocalDate,
            hourOfDay = resolvedHour,
            dayOfWeek = resolvedDow,
            timeBlock = resolvedTimeBlock,
            source = source,
            audioDeviceName = audioDeviceName,
            bucket = finalBucket,
            tags = mergedTags,
            syncedToNotebook = syncedToNotebook,
            notebookPageRef = notebookPageRef,
            promotedRitualId = null,
            promotedRewardId = null,
            deviceOrigin = "Android",
            mediaSummary = mediaSummary,
            relatedEntryIds = mergedRelatedIds,
            audioFilePath = audioFilePath,
            transcriptionEngine = transcriptionEngine,
            rewordPending = rewordPending,
            rawUnrewordedText = rawUnrewordedText ?: if (rewordPending) cleaned else null,
        )

        val traceEntity = ClassificationTraceEntity(
            id = UUID.randomUUID().toString(),
            entryId = entryId,
            engine = outcome.engine,
            modelVersion = outcome.modelVersion,
            initialBucket = outcome.bucket,
            finalBucket = finalBucket,
            confidence = outcome.confidence,
            ritualScore = outcome.ritualScore,
            rewardScore = outcome.rewardScore,
            matchedSignals = outcome.matchedSignals,
            reasoningSummary = outcome.reasoningSummary,
            latencyMs = outcome.latencyMs,
            classifiedAtEpochMs = now,
            wasManuallyOverridden = overridden,
            overrideReason = if (overridden) (overrideReason ?: "Adjusted during capture") else null,
            overriddenAtEpochMs = if (overridden) now else null,
            mentionedDateCue = placement?.mentionedDateCue ?: explicitLocalDate,
            dateResolutionSummary = placement?.dateResolutionSummary
                ?: explicitLocalDate?.let { "Date tag $it (time unclassified)" },
            placementSummary = placement?.placementSummary,
            crossReferencedEntryIds = outcome.crossReferencedEntryIds,
            crossReferenceSummary = outcome.crossReferenceSummary,
            ideaScore = outcome.ideaScore,
            gratitudeScore = outcome.gratitudeScore,
            assignedBuckets = if (overridden) {
                (listOf(finalBucket) + outcome.assignedBuckets.filter { it != BucketType.OTHERS && it != finalBucket }).distinct()
            } else {
                outcome.assignedBuckets
            },
            bucketSpans = outcome.bucketSpans,
        )

        dao.insertEntryWithTrace(entryEntity, traceEntity)
        appContext?.let { ctx ->
            if (rewordPending) {
                RewordRetryWorker.enqueue(ctx)
            }
            if (settingsStore.settings.value.autoSyncOnCapture) {
                AutoSyncScheduler.enqueueImmediateCaptureSync(ctx)
            }
        }
        return CaptureWithTrace(entryEntity.toDomain(), traceEntity.toDomain())
    }

    suspend fun retryPendingReword(entryId: String): Boolean {
        val ctx = appContext ?: return false
        val row = dao.getCaptureWithTrace(entryId) ?: return false
        val sourceText = row.entry.rawUnrewordedText?.takeIf { it.isNotBlank() } ?: row.entry.rawText
        val settings = settingsStore.settings.value
        val result = rewordingEngine.polish(
            context = ctx,
            rawText = sourceText,
            settings = settings,
        )
        if (!result.rewordSucceeded) return false
        val updatedText = result.polishedText.trim().ifBlank { sourceText }
        dao.updateRewordedEntryText(
            entryId = entryId,
            rawText = updatedText,
            rewordPending = false,
            updatedAt = System.currentTimeMillis(),
        )
        reclassifyWithCurrentAi(entryId)
        return true
    }

    suspend fun processAllPendingRewords(): PendingRewordReport {
        val pending = dao.getPendingRewordCaptures()
        var resolved = 0
        pending.forEach { row ->
            if (retryPendingReword(row.entry.id)) {
                resolved++
            }
        }
        val remaining = dao.getPendingRewordCaptures().size
        return PendingRewordReport(resolvedCount = resolved, remainingPending = remaining)
    }

    suspend fun reclassifyWithCurrentAi(entryId: String): CaptureWithTrace? {
        val row = dao.getCaptureWithTrace(entryId) ?: return null
        val settings = settingsStore.settings.value
        val allEntries = dao.getAllCapturesWithTrace().map { it.entry.toDomain() }
        val allRituals = dao.getAllRituals().map { it.toDomain() }
        val allRewards = dao.getAllRewards().map { it.toDomain() }
        val crossContext = CrossReferenceContextBuilder.build(
            rawText = row.entry.rawText,
            targetEntryId = entryId,
            targetTimestampMs = row.entry.createdAtEpochMs,
            allEntries = allEntries,
            rituals = allRituals,
            rewards = allRewards,
        )
        val outcome = aiClassifier.classify(
            rawText = row.entry.rawText,
            crossContext = crossContext,
            settings = settings,
            appContext = appContext,
        )
        val placement = DateAndPlacementResolver.resolve(row.entry.rawText, allEntries, allRituals, allRewards)
        val now = System.currentTimeMillis()
        val updatedEntry = row.entry.copy(
            bucket = outcome.bucket,
            tags = outcome.suggestedTags.ifEmpty { row.entry.tags },
            relatedEntryIds = (placement.relatedEntryIds + outcome.crossReferencedEntryIds).distinct(),
            updatedAtEpochMs = now,
        )
        val updatedTrace = ClassificationTraceEntity(
            id = row.trace?.id ?: UUID.randomUUID().toString(),
            entryId = entryId,
            engine = outcome.engine,
            modelVersion = outcome.modelVersion,
            initialBucket = outcome.bucket,
            finalBucket = outcome.bucket,
            confidence = outcome.confidence,
            ritualScore = outcome.ritualScore,
            rewardScore = outcome.rewardScore,
            matchedSignals = outcome.matchedSignals,
            reasoningSummary = outcome.reasoningSummary,
            latencyMs = outcome.latencyMs,
            classifiedAtEpochMs = now,
            wasManuallyOverridden = false,
            overrideReason = null,
            overriddenAtEpochMs = null,
            mentionedDateCue = row.trace?.mentionedDateCue ?: placement.mentionedDateCue,
            dateResolutionSummary = row.trace?.dateResolutionSummary ?: placement.dateResolutionSummary,
            placementSummary = placement.placementSummary,
            crossReferencedEntryIds = outcome.crossReferencedEntryIds,
            crossReferenceSummary = outcome.crossReferenceSummary,
            ideaScore = outcome.ideaScore,
            gratitudeScore = outcome.gratitudeScore,
            assignedBuckets = outcome.assignedBuckets,
            bucketSpans = outcome.bucketSpans,
        )
        dao.insertEntryWithTrace(updatedEntry, updatedTrace)
        return CaptureWithTrace(updatedEntry.toDomain(), updatedTrace.toDomain())
    }

    suspend fun reclassifyPendingEntries(): Int {
        val pending = dao.getAllCapturesWithTrace()
            .filter { row ->
                row.trace?.engine?.contains("Pending", ignoreCase = true) == true ||
                    row.trace?.engine?.contains("Heuristic", ignoreCase = true) == true
            }
        var updatedCount = 0
        pending.forEach { row ->
            val updated = reclassifyWithCurrentAi(row.entry.id)
            if (updated?.trace?.engine?.contains("Pending", ignoreCase = true) == false) {
                updatedCount++
            }
        }
        return updatedCount
    }

    suspend fun overrideBucket(
        entryId: String,
        newBucket: BucketType,
        reason: String? = null,
    ) {
        val row = dao.getCaptureWithTrace(entryId) ?: return
        val now = System.currentTimeMillis()
        dao.updateEntryBucket(entryId, newBucket, now)
        val trace = row.trace
        if (trace != null) {
            val updatedAssigned = (listOf(newBucket) + trace.assignedBuckets.filter { it != BucketType.OTHERS && it != newBucket }).distinct()
            dao.updateTrace(
                trace.copy(
                    finalBucket = newBucket,
                    assignedBuckets = updatedAssigned,
                    wasManuallyOverridden = newBucket != trace.initialBucket,
                    overrideReason = reason?.takeIf { it.isNotBlank() } ?: "User reclassified in Notebook",
                    overriddenAtEpochMs = now,
                ),
            )
        }
    }

    suspend fun toggleAssignedBucket(
        entryId: String,
        bucket: BucketType,
    ) {
        val row = dao.getCaptureWithTrace(entryId) ?: return
        val now = System.currentTimeMillis()
        val trace = row.trace
        val currentList = trace?.assignedBuckets?.ifEmpty { listOf(row.entry.bucket) } ?: listOf(row.entry.bucket)
        val nextList = if (bucket == BucketType.OTHERS) {
            listOf(BucketType.OTHERS)
        } else if (bucket in currentList) {
            val remaining = currentList.filter { it != bucket }
            remaining.ifEmpty { listOf(BucketType.OTHERS) }
        } else {
            (currentList.filter { it != BucketType.OTHERS } + bucket).distinct()
        }
        val nextPrimary = nextList.first()
        dao.updateEntryBucket(entryId, nextPrimary, now)
        if (trace != null) {
            dao.updateTrace(
                trace.copy(
                    finalBucket = nextPrimary,
                    assignedBuckets = nextList,
                    wasManuallyOverridden = nextList != listOf(trace.initialBucket),
                    overrideReason = "Multi-bucket selection updated",
                    overriddenAtEpochMs = now,
                ),
            )
        }
    }

    suspend fun updateNotebookSync(
        entryId: String,
        synced: Boolean,
        pageRef: String?,
    ) {
        dao.updateNotebookSync(
            entryId = entryId,
            synced = synced,
            pageRef = pageRef?.trim()?.takeIf { it.isNotEmpty() },
            updatedAt = System.currentTimeMillis(),
        )
    }

    suspend fun deleteCapture(entryId: String) {
        dao.deleteEntry(entryId)
        dao.insertTombstone(SyncTombstoneEntity(entryId, "entry", System.currentTimeMillis()))
    }

    suspend fun promoteCaptureToRitual(
        entry: CaptureEntry,
        cueWindow: String = entry.timeBlock.label,
    ): DailyRitual {
        val now = System.currentTimeMillis()
        val ritualId = UUID.randomUUID().toString()
        val ritual = DailyRitualEntity(
            id = ritualId,
            title = entry.rawText,
            cueWindow = cueWindow,
            sourceEntryId = entry.id,
            currentStreak = 0,
            bestStreak = 0,
            isActive = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        dao.insertRitual(ritual)
        dao.updateEntry(
            entry.copy(
                bucket = BucketType.DAILY_RITUAL,
                promotedRitualId = ritualId,
                updatedAtEpochMs = now,
            ).toEntity(),
        )
        return ritual.toDomain()
    }

    suspend fun createRitual(title: String, cueWindow: String): DailyRitual {
        val now = System.currentTimeMillis()
        val ritual = DailyRitualEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            cueWindow = cueWindow.trim().ifBlank { "Anytime daily" },
            sourceEntryId = null,
            currentStreak = 0,
            bestStreak = 0,
            isActive = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        dao.insertRitual(ritual)
        return ritual.toDomain()
    }

    suspend fun toggleRitualActive(ritual: DailyRitual) {
        dao.updateRitual(
            ritual.copy(
                isActive = !ritual.isActive,
                updatedAtEpochMs = System.currentTimeMillis(),
            ).toEntity(),
        )
    }

    suspend fun deleteRitual(ritualId: String) {
        dao.deleteRitual(ritualId)
        dao.insertTombstone(SyncTombstoneEntity(ritualId, "ritual", System.currentTimeMillis()))
    }

    suspend fun recordRitualCheckIn(
        ritual: DailyRitual,
        status: RitualCheckStatus,
        reflectionNote: String,
        dateIso: String = LocalDate.now().toString(),
    ) {
        val now = System.currentTimeMillis()
        val existing = dao.getCheckInsForRitual(ritual.id).firstOrNull { it.dateIso == dateIso }
        val checkIn = RitualCheckInEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            ritualId = ritual.id,
            dateIso = dateIso,
            status = status,
            reflectionNote = reflectionNote.trim(),
            checkedInAtEpochMs = now,
        )
        dao.upsertCheckIn(checkIn)

        val checkIns = dao.getCheckInsForRitual(ritual.id)
        val streak = computeStreak(checkIns.map { it.dateIso to it.status }, LocalDate.parse(dateIso))
        val best = maxOf(ritual.bestStreak, streak)
        dao.updateRitual(
            ritual.copy(
                currentStreak = streak,
                bestStreak = best,
                updatedAtEpochMs = now,
            ).toEntity(),
        )

        if (status == RitualCheckStatus.FOLLOWED && existing?.status != RitualCheckStatus.FOLLOWED) {
            dao.getAllRewards()
                .filter { it.linkedRitualId == ritual.id && it.status == RewardStatus.LOCKED }
                .forEach { reward ->
                    val nextCompleted = (reward.completedSteps + 1).coerceAtMost(reward.targetSteps)
                    val unlocked = nextCompleted >= reward.targetSteps
                    dao.updateReward(
                        reward.copy(
                            completedSteps = nextCompleted,
                            status = if (unlocked) RewardStatus.READY_TO_CLAIM else RewardStatus.LOCKED,
                            unlockedAtEpochMs = if (unlocked) now else reward.unlockedAtEpochMs,
                            updatedAtEpochMs = now,
                        ),
                    )
                }
        }
    }

    suspend fun promoteCaptureToReward(
        entry: CaptureEntry,
        milestoneTitle: String,
        targetSteps: Int,
        linkedRitualId: String? = null,
    ): MilestoneReward {
        val now = System.currentTimeMillis()
        val rewardId = UUID.randomUUID().toString()
        val reward = MilestoneRewardEntity(
            id = rewardId,
            title = entry.rawText,
            milestoneTitle = milestoneTitle.trim().ifBlank { "Complete linked milestone" },
            targetSteps = targetSteps.coerceAtLeast(1),
            completedSteps = 0,
            linkedRitualId = linkedRitualId,
            status = RewardStatus.LOCKED,
            sourceEntryId = entry.id,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            unlockedAtEpochMs = null,
            claimedAtEpochMs = null,
        )
        dao.insertReward(reward)
        dao.updateEntry(
            entry.copy(
                bucket = BucketType.MILESTONE_REWARD,
                promotedRewardId = rewardId,
                updatedAtEpochMs = now,
            ).toEntity(),
        )
        return reward.toDomain()
    }

    suspend fun createReward(
        title: String,
        milestoneTitle: String,
        targetSteps: Int,
        linkedRitualId: String? = null,
    ): MilestoneReward {
        val now = System.currentTimeMillis()
        val reward = MilestoneRewardEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            milestoneTitle = milestoneTitle.trim().ifBlank { "Complete core milestone" },
            targetSteps = targetSteps.coerceAtLeast(1),
            completedSteps = 0,
            linkedRitualId = linkedRitualId,
            status = RewardStatus.LOCKED,
            sourceEntryId = null,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            unlockedAtEpochMs = null,
            claimedAtEpochMs = null,
        )
        dao.insertReward(reward)
        return reward.toDomain()
    }

    suspend fun incrementMilestoneStep(reward: MilestoneReward) {
        if (reward.status != RewardStatus.LOCKED) return
        val now = System.currentTimeMillis()
        val nextCompleted = (reward.completedSteps + 1).coerceAtMost(reward.targetSteps)
        val unlocked = nextCompleted >= reward.targetSteps
        dao.updateReward(
            reward.copy(
                completedSteps = nextCompleted,
                status = if (unlocked) RewardStatus.READY_TO_CLAIM else RewardStatus.LOCKED,
                unlockedAtEpochMs = if (unlocked) now else null,
                updatedAtEpochMs = now,
            ).toEntity(),
        )
    }

    suspend fun claimReward(reward: MilestoneReward) {
        if (reward.status == RewardStatus.CLAIMED) return
        val now = System.currentTimeMillis()
        dao.updateReward(
            reward.copy(
                completedSteps = reward.targetSteps,
                status = RewardStatus.CLAIMED,
                unlockedAtEpochMs = reward.unlockedAtEpochMs ?: now,
                claimedAtEpochMs = now,
                updatedAtEpochMs = now,
            ).toEntity(),
        )
    }

    suspend fun deleteReward(rewardId: String) {
        dao.deleteReward(rewardId)
        dao.insertTombstone(SyncTombstoneEntity(rewardId, "reward", System.currentTimeMillis()))
    }

    suspend fun buildSyncEnvelope(): SyncEnvelope {
        val rows = dao.getAllCapturesWithTrace()
        return SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = System.currentTimeMillis(),
            originDevice = "Android",
            entries = rows.map { it.entry.toDomain() },
            traces = rows.mapNotNull { it.trace?.toDomain() },
            rituals = dao.getAllRituals().map { it.toDomain() },
            checkIns = dao.getAllCheckIns().map { it.toDomain() },
            rewards = dao.getAllRewards().map { it.toDomain() },
            tombstones = dao.getAllTombstones().map { SyncTombstone(it.id, it.entityType, it.deletedAtEpochMs) },
            syncedSettings = settingsStore.toSyncedSettings(),
        )
    }

    suspend fun applyMergedEnvelope(merged: SyncEnvelope) {
        merged.syncedSettings?.let { settingsStore.applyRemoteSyncedSettings(it) }
        merged.tombstones.forEach { t ->
            dao.insertTombstone(SyncTombstoneEntity(t.id, t.entityType, t.deletedAtEpochMs))
            when (t.entityType) {
                "entry" -> dao.deleteEntry(t.id)
                "ritual" -> dao.deleteRitual(t.id)
                "reward" -> dao.deleteReward(t.id)
            }
        }
        val tracesByEntry = merged.traces.associateBy { it.entryId }
        merged.entries.forEach { entry ->
            val trace = tracesByEntry[entry.id]
            if (trace != null) {
                dao.insertEntryWithTrace(entry.toEntity(), trace.toEntity())
            } else {
                dao.insertEntry(entry.toEntity())
            }
        }
        merged.rituals.forEach { dao.insertRitual(it.toEntity()) }
        merged.checkIns.forEach { dao.upsertCheckIn(it.toEntity()) }
        merged.rewards.forEach { dao.insertReward(it.toEntity()) }
    }

    suspend fun generateAiSynthesis(): AiSynthesisReport {
        val entries = dao.getAllCapturesWithTrace().map { it.entry.toDomain() }
        val rituals = dao.getAllRituals().map { it.toDomain() }
        val rewards = dao.getAllRewards().map { it.toDomain() }
        val settings = settingsStore.settings.value
        return aiClassifier.synthesize(
            entries = entries,
            rituals = rituals,
            rewards = rewards,
            settings = settings,
            appContext = appContext,
        )
    }

    internal fun computeStreak(
        history: List<Pair<String, RitualCheckStatus>>,
        anchorDate: LocalDate,
    ): Int {
        val byDate = history.associate { LocalDate.parse(it.first) to it.second }
        var cursor = anchorDate
        var streak = 0
        while (true) {
            val st = byDate[cursor]
            if (st == RitualCheckStatus.FOLLOWED || st == RitualCheckStatus.PARTIAL) {
                streak++
                cursor = cursor.minusDays(1)
            } else {
                break
            }
        }
        return streak
    }
}
