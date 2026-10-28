package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.dto.decodeWire
import com.learnrun.core.data.network.dto.goal
import com.learnrun.core.data.network.dto.goalOrNull
import com.learnrun.core.data.network.dto.pace
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toId
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import java.time.ZoneId

fun StageLadder.toCreateDto(): StageLadderCreateDto =
    StageLadderCreateDto(
        id.value,
        axis.name,
        targetDistanceMeters,
        source.name,
        ladderReservationId?.value,
        goalChangeReservationId?.value,
        basisRunId?.value,
        basisMeasurementId?.value,
        firstStageNumber,
        firstStageGoal.toDto(),
        firstPaceRange.toDto(),
        maxStageNumber,
        ruleVersion,
        createdAt,
        appliedAt,
        profileChangeId?.value,
        appliedProfileGoal?.let { AppliedProfileGoalDto(it.axis.name, it.goal?.toDto(), it.targetDistanceMeters) },
    )

fun StageLadderDto.toCreateDto(): StageLadderCreateDto =
    StageLadderCreateDto(
        id,
        axis,
        targetDistanceMeters,
        source,
        ladderReservationId,
        goalChangeReservationId,
        basisRunId,
        basisMeasurementId,
        firstStageNumber,
        firstStageGoal,
        firstPaceRange,
        maxStageNumber,
        ruleVersion,
        createdAt,
        appliedAt,
        profileChangeId,
        appliedProfileGoal,
    )

fun StageLadderCreateDto.withMetadata(
    userId: Id,
    revision: Long,
    updatedAt: java.time.Instant,
): StageLadderDto =
    StageLadderDto(
        id,
        axis,
        targetDistanceMeters,
        source,
        ladderReservationId,
        goalChangeReservationId,
        basisRunId,
        basisMeasurementId,
        firstStageNumber,
        firstStageGoal,
        firstPaceRange,
        maxStageNumber,
        ruleVersion,
        createdAt,
        appliedAt,
        userId.value,
        revision,
        updatedAt,
        profileChangeId,
        appliedProfileGoal,
    )

fun StageLadderDto.toDomain(expectedUserId: Id): DomainResult<StageLadder> =
    decodeWire {
        if (userId != expectedUserId.value) fail(ValidationCodes.MISMATCH, "userId")
        valid(
            StageLadder(
                id.toId(),
                expectedUserId,
                code<Axis>(axis, "axis"),
                targetDistanceMeters,
                code<LadderSource>(source, "source"),
                ladderReservationId?.toId(),
                goalChangeReservationId?.toId(),
                basisRunId?.toId(),
                basisMeasurementId?.toId(),
                firstStageNumber,
                nested("firstStageGoal") { goal(firstStageGoal) },
                pace(firstPaceRange, "firstPaceRange"),
                maxStageNumber,
                ruleVersion,
                createdAt,
                appliedAt,
                revision,
                updatedAt,
                profileChangeId?.toId(),
                appliedProfileGoal?.let {
                    nested("appliedProfileGoal") {
                        valid(
                            AppliedProfileGoal(
                                code<Axis>(it.axis, "axis"),
                                goalOrNull(it.goal, "goal"),
                                it.targetDistanceMeters,
                            ).validate(),
                        )
                    }
                },
            ).validate(),
        )
    }

fun WeeklyRunGuide.toUpsertDto(): WeeklyRunGuideUpsertDto =
    WeeklyRunGuideUpsertDto(
        weekStart,
        zoneId.id,
        weeklyFrequency,
        axis.name,
        slotKinds.map { it.name },
        recognizedRunIds.map { it.value }.sorted(),
        lowerStageSuggestedAt,
    )

fun WeeklyRunGuideDto.toUpsertDto(): WeeklyRunGuideUpsertDto =
    WeeklyRunGuideUpsertDto(weekStart, zoneId, weeklyFrequency, axis, slotKinds, recognizedRunIds, lowerStageSuggestedAt)

fun WeeklyRunGuideUpsertDto.withMetadata(
    createdAt: java.time.Instant,
    revision: Long,
    updatedAt: java.time.Instant,
): WeeklyRunGuideDto =
    WeeklyRunGuideDto(
        weekStart,
        zoneId,
        weeklyFrequency,
        axis,
        slotKinds,
        recognizedRunIds,
        lowerStageSuggestedAt,
        recognizedRunIds.size,
        createdAt,
        revision,
        updatedAt,
    )

fun WeeklyRunGuideDto.toDomain(userId: Id): DomainResult<WeeklyRunGuide> =
    decodeWire {
        if (recognizedRunIds.distinct().size != recognizedRunIds.size || completedRuns != recognizedRunIds.size) {
            fail(ValidationCodes.MISMATCH, "completedRuns")
        }
        val zone = runCatching { ZoneId.of(zoneId) }.getOrElse { fail(ValidationCodes.INVALID_FORMAT, "zoneId") }
        valid(
            WeeklyRunGuide(
                userId,
                weekStart,
                zone,
                weeklyFrequency,
                code<Axis>(axis, "axis"),
                each("slotKinds", slotKinds) { code<RunSlotKind>(it, "") },
                recognizedRunIds.map { it.toId() }.toSet(),
                lowerStageSuggestedAt,
                createdAt,
                revision,
                updatedAt,
            ).validate(),
        )
    }
