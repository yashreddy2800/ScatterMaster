package com.scattermaster.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.BucketWordSpan
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.ClassificationTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.RewardStatus
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.data.model.RitualCheckStatus
import com.scattermaster.app.data.model.TimeBlock
import kotlinx.serialization.json.Json

@Entity(
    tableName = "capture_entries",
    indices = [
        Index("createdAtEpochMs"),
        Index("localDate"),
        Index("bucket"),
    ],
)
data class CaptureEntryEntity(
    @PrimaryKey val id: String,
    val rawText: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val localDate: String,
    val hourOfDay: Int,
    val dayOfWeek: Int,
    val timeBlock: TimeBlock,
    val source: CaptureSource,
    val audioDeviceName: String?,
    val bucket: BucketType,
    val tags: List<String>,
    val syncedToNotebook: Boolean,
    val notebookPageRef: String?,
    val promotedRitualId: String?,
    val promotedRewardId: String?,
    val deviceOrigin: String = "Android",
    val mediaSummary: String? = null,
    val relatedEntryIds: List<String> = emptyList(),
    val audioFilePath: String? = null,
    val transcriptionEngine: String? = null,
    val rewordPending: Boolean = false,
    val rawUnrewordedText: String? = null,
)

@Entity(
    tableName = "classification_traces",
    foreignKeys = [
        ForeignKey(
            entity = CaptureEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("entryId", unique = true)],
)
data class ClassificationTraceEntity(
    @PrimaryKey val id: String,
    val entryId: String,
    val engine: String,
    val modelVersion: String,
    val initialBucket: BucketType,
    val finalBucket: BucketType,
    val confidence: Float,
    val ritualScore: Float,
    val rewardScore: Float,
    val matchedSignals: List<String>,
    val reasoningSummary: String,
    val latencyMs: Long,
    val classifiedAtEpochMs: Long,
    val wasManuallyOverridden: Boolean,
    val overrideReason: String?,
    val overriddenAtEpochMs: Long?,
    val mentionedDateCue: String? = null,
    val dateResolutionSummary: String? = null,
    val placementSummary: String? = null,
    val crossReferencedEntryIds: List<String> = emptyList(),
    val crossReferenceSummary: String? = null,
    val ideaScore: Float = 0f,
    val gratitudeScore: Float = 0f,
    val assignedBuckets: List<BucketType> = emptyList(),
    val bucketSpans: List<BucketWordSpan> = emptyList(),
)

data class CaptureWithTraceRow(
    @Embedded val entry: CaptureEntryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "entryId",
    )
    val trace: ClassificationTraceEntity?,
)

@Entity(tableName = "daily_rituals")
data class DailyRitualEntity(
    @PrimaryKey val id: String,
    val title: String,
    val cueWindow: String,
    val sourceEntryId: String?,
    val currentStreak: Int,
    val bestStreak: Int,
    val isActive: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
)

@Entity(
    tableName = "ritual_check_ins",
    foreignKeys = [
        ForeignKey(
            entity = DailyRitualEntity::class,
            parentColumns = ["id"],
            childColumns = ["ritualId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("ritualId", "dateIso", unique = true), Index("dateIso")],
)
data class RitualCheckInEntity(
    @PrimaryKey val id: String,
    val ritualId: String,
    val dateIso: String,
    val status: RitualCheckStatus,
    val reflectionNote: String,
    val checkedInAtEpochMs: Long,
)

@Entity(tableName = "milestone_rewards")
data class MilestoneRewardEntity(
    @PrimaryKey val id: String,
    val title: String,
    val milestoneTitle: String,
    val targetSteps: Int,
    val completedSteps: Int,
    val linkedRitualId: String?,
    val status: RewardStatus,
    val sourceEntryId: String?,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    val unlockedAtEpochMs: Long?,
    val claimedAtEpochMs: Long?,
)

@Entity(tableName = "sync_tombstones")
data class SyncTombstoneEntity(
    @PrimaryKey val id: String,
    val entityType: String,
    val deletedAtEpochMs: Long,
)

class ScatterTypeConverters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromStringList(value: List<String>): String = json.encodeToString(value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(value) }.getOrDefault(emptyList())

    @TypeConverter
    fun fromBucket(value: BucketType): String = value.name

    @TypeConverter
    fun toBucket(value: String): BucketType =
        runCatching { BucketType.valueOf(value) }.getOrDefault(BucketType.OTHERS)

    @TypeConverter
    fun fromBucketList(value: List<BucketType>): String =
        json.encodeToString(value.map { it.name })

    @TypeConverter
    fun toBucketList(value: String): List<BucketType> =
        runCatching {
            json.decodeFromString<List<String>>(value)
                .mapNotNull { name -> runCatching { BucketType.valueOf(name) }.getOrNull() }
        }.getOrDefault(emptyList())

    @TypeConverter
    fun fromBucketSpanList(value: List<BucketWordSpan>): String =
        json.encodeToString(value)

    @TypeConverter
    fun toBucketSpanList(value: String): List<BucketWordSpan> =
        runCatching { json.decodeFromString<List<BucketWordSpan>>(value) }.getOrDefault(emptyList())

    @TypeConverter
    fun fromSource(value: CaptureSource): String = value.name

    @TypeConverter
    fun toSource(value: String): CaptureSource =
        runCatching { CaptureSource.valueOf(value) }.getOrDefault(CaptureSource.MANUAL)

    @TypeConverter
    fun fromTimeBlock(value: TimeBlock): String = value.name

    @TypeConverter
    fun toTimeBlock(value: String): TimeBlock = TimeBlock.valueOf(value)

    @TypeConverter
    fun fromCheckStatus(value: RitualCheckStatus): String = value.name

    @TypeConverter
    fun toCheckStatus(value: String): RitualCheckStatus = RitualCheckStatus.valueOf(value)

    @TypeConverter
    fun fromRewardStatus(value: RewardStatus): String = value.name

    @TypeConverter
    fun toRewardStatus(value: String): RewardStatus = RewardStatus.valueOf(value)
}

fun CaptureEntryEntity.toDomain() = CaptureEntry(
    id = id,
    rawText = rawText,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    localDate = localDate,
    hourOfDay = hourOfDay,
    dayOfWeek = dayOfWeek,
    timeBlock = timeBlock,
    source = source,
    audioDeviceName = audioDeviceName,
    bucket = bucket,
    tags = tags,
    syncedToNotebook = syncedToNotebook,
    notebookPageRef = notebookPageRef,
    promotedRitualId = promotedRitualId,
    promotedRewardId = promotedRewardId,
    deviceOrigin = deviceOrigin,
    mediaSummary = mediaSummary,
    relatedEntryIds = relatedEntryIds,
    audioFilePath = audioFilePath,
    transcriptionEngine = transcriptionEngine,
    rewordPending = rewordPending,
    rawUnrewordedText = rawUnrewordedText,
)

fun CaptureEntry.toEntity() = CaptureEntryEntity(
    id = id,
    rawText = rawText,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    localDate = localDate,
    hourOfDay = hourOfDay,
    dayOfWeek = dayOfWeek,
    timeBlock = timeBlock,
    source = source,
    audioDeviceName = audioDeviceName,
    bucket = bucket,
    tags = tags,
    syncedToNotebook = syncedToNotebook,
    notebookPageRef = notebookPageRef,
    promotedRitualId = promotedRitualId,
    promotedRewardId = promotedRewardId,
    deviceOrigin = deviceOrigin,
    mediaSummary = mediaSummary,
    relatedEntryIds = relatedEntryIds,
    audioFilePath = audioFilePath,
    transcriptionEngine = transcriptionEngine,
    rewordPending = rewordPending,
    rawUnrewordedText = rawUnrewordedText,
)

fun ClassificationTraceEntity.toDomain() = ClassificationTrace(
    id = id,
    entryId = entryId,
    engine = engine,
    modelVersion = modelVersion,
    initialBucket = initialBucket,
    finalBucket = finalBucket,
    confidence = confidence,
    ritualScore = ritualScore,
    rewardScore = rewardScore,
    matchedSignals = matchedSignals,
    reasoningSummary = reasoningSummary,
    latencyMs = latencyMs,
    classifiedAtEpochMs = classifiedAtEpochMs,
    wasManuallyOverridden = wasManuallyOverridden,
    overrideReason = overrideReason,
    overriddenAtEpochMs = overriddenAtEpochMs,
    mentionedDateCue = mentionedDateCue,
    dateResolutionSummary = dateResolutionSummary,
    placementSummary = placementSummary,
    crossReferencedEntryIds = crossReferencedEntryIds,
    crossReferenceSummary = crossReferenceSummary,
    ideaScore = ideaScore,
    gratitudeScore = gratitudeScore,
    assignedBuckets = assignedBuckets.ifEmpty { listOf(finalBucket) },
    bucketSpans = bucketSpans,
)

fun ClassificationTrace.toEntity() = ClassificationTraceEntity(
    id = id,
    entryId = entryId,
    engine = engine,
    modelVersion = modelVersion,
    initialBucket = initialBucket,
    finalBucket = finalBucket,
    confidence = confidence,
    ritualScore = ritualScore,
    rewardScore = rewardScore,
    matchedSignals = matchedSignals,
    reasoningSummary = reasoningSummary,
    latencyMs = latencyMs,
    classifiedAtEpochMs = classifiedAtEpochMs,
    wasManuallyOverridden = wasManuallyOverridden,
    overrideReason = overrideReason,
    overriddenAtEpochMs = overriddenAtEpochMs,
    mentionedDateCue = mentionedDateCue,
    dateResolutionSummary = dateResolutionSummary,
    placementSummary = placementSummary,
    crossReferencedEntryIds = crossReferencedEntryIds,
    crossReferenceSummary = crossReferenceSummary,
    ideaScore = ideaScore,
    gratitudeScore = gratitudeScore,
    assignedBuckets = assignedBuckets.ifEmpty { listOf(finalBucket) },
    bucketSpans = bucketSpans,
)

fun CaptureWithTraceRow.toDomain() = CaptureWithTrace(
    entry = entry.toDomain(),
    trace = trace?.toDomain(),
)

fun DailyRitualEntity.toDomain() = DailyRitual(
    id = id,
    title = title,
    cueWindow = cueWindow,
    sourceEntryId = sourceEntryId,
    currentStreak = currentStreak,
    bestStreak = bestStreak,
    isActive = isActive,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun DailyRitual.toEntity() = DailyRitualEntity(
    id = id,
    title = title,
    cueWindow = cueWindow,
    sourceEntryId = sourceEntryId,
    currentStreak = currentStreak,
    bestStreak = bestStreak,
    isActive = isActive,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun RitualCheckInEntity.toDomain() = RitualCheckIn(
    id = id,
    ritualId = ritualId,
    dateIso = dateIso,
    status = status,
    reflectionNote = reflectionNote,
    checkedInAtEpochMs = checkedInAtEpochMs,
)

fun RitualCheckIn.toEntity() = RitualCheckInEntity(
    id = id,
    ritualId = ritualId,
    dateIso = dateIso,
    status = status,
    reflectionNote = reflectionNote,
    checkedInAtEpochMs = checkedInAtEpochMs,
)

fun MilestoneRewardEntity.toDomain() = MilestoneReward(
    id = id,
    title = title,
    milestoneTitle = milestoneTitle,
    targetSteps = targetSteps,
    completedSteps = completedSteps,
    linkedRitualId = linkedRitualId,
    status = status,
    sourceEntryId = sourceEntryId,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    unlockedAtEpochMs = unlockedAtEpochMs,
    claimedAtEpochMs = claimedAtEpochMs,
)

fun MilestoneReward.toEntity() = MilestoneRewardEntity(
    id = id,
    title = title,
    milestoneTitle = milestoneTitle,
    targetSteps = targetSteps,
    completedSteps = completedSteps,
    linkedRitualId = linkedRitualId,
    status = status,
    sourceEntryId = sourceEntryId,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    unlockedAtEpochMs = unlockedAtEpochMs,
    claimedAtEpochMs = claimedAtEpochMs,
)
