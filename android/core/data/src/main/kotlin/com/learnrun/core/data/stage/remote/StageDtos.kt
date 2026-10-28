@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class)

package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.dto.GoalDto
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.LocalDateSerializer
import com.learnrun.core.data.network.dto.PaceRangeDto
import com.learnrun.core.data.network.dto.UuidSerializer
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Serializable
data class AppliedProfileGoalDto(
    val axis: String,
    val goal: GoalDto?,
    val targetDistanceMeters: Double?,
)

@Serializable
data class StageLadderCreateDto(
    val id: UUID,
    val axis: String,
    val targetDistanceMeters: Double?,
    val source: String,
    val ladderReservationId: UUID?,
    val goalChangeReservationId: UUID?,
    val basisRunId: UUID?,
    val basisMeasurementId: UUID?,
    val firstStageNumber: Int,
    val firstStageGoal: GoalDto,
    val firstPaceRange: PaceRangeDto,
    val maxStageNumber: Int,
    val ruleVersion: String,
    val createdAt: Instant,
    val appliedAt: Instant,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val profileChangeId: UUID? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val appliedProfileGoal: AppliedProfileGoalDto? = null,
)

@Serializable
data class StageLadderDto(
    val id: UUID,
    val axis: String,
    val targetDistanceMeters: Double?,
    val source: String,
    val ladderReservationId: UUID?,
    val goalChangeReservationId: UUID?,
    val basisRunId: UUID?,
    val basisMeasurementId: UUID?,
    val firstStageNumber: Int,
    val firstStageGoal: GoalDto,
    val firstPaceRange: PaceRangeDto,
    val maxStageNumber: Int,
    val ruleVersion: String,
    val createdAt: Instant,
    val appliedAt: Instant,
    val userId: UUID,
    val revision: Long,
    val updatedAt: Instant,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val profileChangeId: UUID? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val appliedProfileGoal: AppliedProfileGoalDto? = null,
)

@Serializable
data class StageLadderBatchDto(
    val mutationId: UUID,
    val items: List<StageLadderCreateDto>,
)

@Serializable
data class StageLadderPageDto(
    val items: List<StageLadderDto>,
)

@Serializable
data class WeeklyRunGuideUpsertDto(
    val weekStart: LocalDate,
    val zoneId: String,
    val weeklyFrequency: Int,
    val axis: String,
    val slotKinds: List<String>,
    val recognizedRunIds: List<UUID>,
    val lowerStageSuggestedAt: Instant?,
)

@Serializable
data class WeeklyRunGuideDto(
    val weekStart: LocalDate,
    val zoneId: String,
    val weeklyFrequency: Int,
    val axis: String,
    val slotKinds: List<String>,
    val recognizedRunIds: List<UUID>,
    val lowerStageSuggestedAt: Instant?,
    val completedRuns: Int,
    val createdAt: Instant,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class WeeklyRunGuideBatchDto(
    val mutationId: UUID,
    val items: List<WeeklyRunGuideUpsertDto>,
)

@Serializable
data class WeeklyRunGuidePageDto(
    val items: List<WeeklyRunGuideDto>,
)
