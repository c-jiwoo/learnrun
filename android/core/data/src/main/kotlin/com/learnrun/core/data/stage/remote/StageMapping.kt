package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.dto.JourneyDto
import com.learnrun.core.data.network.dto.decodeWire
import com.learnrun.core.data.network.dto.goal
import com.learnrun.core.data.network.dto.goalOrNull
import com.learnrun.core.data.network.dto.pace
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toId
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.domain.stage.model.isJourneyRuleVersion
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
        journeyId = journeyId?.value,
        journeyIndex = journeyIndex,
        kind = kind?.name,
        fixedDurationMs = fixedDurationMs,
        finalTargetDistanceMeters = finalTargetDistanceMeters,
        finalTargetRecordMs = finalTargetRecordMs,
        journeyGoal = journeyGoal?.toDto(),
        // stage-1.x 사다리는 도메인에서 null이고 wire에서는 false다.
        intermediateGoal = intermediateGoal ?: false,
        previousLadderId = previousLadderId?.value,
        startVdot = startVdot,
        firstGap = firstGap,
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
        journeyId = journeyId,
        journeyIndex = journeyIndex,
        kind = kind,
        fixedDurationMs = fixedDurationMs,
        finalTargetDistanceMeters = finalTargetDistanceMeters,
        finalTargetRecordMs = finalTargetRecordMs,
        journeyGoal = journeyGoal,
        intermediateGoal = intermediateGoal,
        previousLadderId = previousLadderId,
        startVdot = startVdot,
        firstGap = firstGap,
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
        journeyId = journeyId,
        journeyIndex = journeyIndex,
        kind = kind,
        fixedDurationMs = fixedDurationMs,
        finalTargetDistanceMeters = finalTargetDistanceMeters,
        finalTargetRecordMs = finalTargetRecordMs,
        journeyGoal = journeyGoal,
        intermediateGoal = intermediateGoal,
        previousLadderId = previousLadderId,
        startVdot = startVdot,
        firstGap = firstGap,
    )

fun StageLadderDto.toDomain(expectedUserId: Id): DomainResult<StageLadder> =
    decodeWire {
        if (userId != expectedUserId.value) fail(ValidationCodes.MISMATCH, "userId")
        val journey = isJourneyRuleVersion(ruleVersion)
        // stage-1.x 사다리는 intermediateGoal false로 온다. 도메인에서는 다른 여정 필드처럼 비워 둔다.
        if (!journey && intermediateGoal) fail(ValidationCodes.MISMATCH, "intermediateGoal")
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
                journeyId = journeyId?.toId(),
                journeyIndex = journeyIndex,
                kind = codeOrNull<JourneyKind>(kind, "kind"),
                fixedDurationMs = fixedDurationMs,
                finalTargetDistanceMeters = finalTargetDistanceMeters,
                finalTargetRecordMs = finalTargetRecordMs,
                journeyGoal = goalOrNull(journeyGoal, "journeyGoal"),
                intermediateGoal = intermediateGoal.takeIf { journey },
                previousLadderId = previousLadderId?.toId(),
                startVdot = startVdot,
                firstGap = firstGap,
            ).validate(),
        )
    }

/**
 * 사다리에서 정해지는 001 Journey 값(종류·축·고정값·여정 목표·단계 수)을 [ladder]에 맞춘다(004 data-model §1).
 * 시작 근거·시각·종료 여부는 foundation 값이라 그대로 둔다. 버티기 Journey의 finalGoal은 고정값이다. stage-1.x 사다리면 바꾸지 않는다.
 */
fun Journey.alignedTo(ladder: StageLadder): Journey {
    val (kind, fixed, final) = ladder.journeyHead() ?: return this
    return copy(kind = kind, axis = ladder.axis, fixedGoal = fixed, finalGoal = final, stageCount = ladder.maxStageNumber)
}

/** wire 본문용 [alignedTo]. 아직 보내지 않은 foundation 델타의 Journey를 서버 사다리에 맞출 때 쓴다. */
fun JourneyDto.alignedTo(ladder: StageLadder): JourneyDto {
    val (kind, fixed, final) = ladder.journeyHead() ?: return this
    return copy(
        kind = kind.name,
        axis = ladder.axis.name,
        fixedGoal = fixed.toDto(),
        finalGoal = final.toDto(),
        stageCount = ladder.maxStageNumber,
    )
}

private fun StageLadder.journeyHead(): Triple<JourneyKind, Goal, Goal>? {
    val kind = kind ?: return null
    val fixed =
        when (axis) {
            Axis.DURATION -> Goal(Axis.DURATION, durationMs = fixedDurationMs ?: return null)
            Axis.DISTANCE -> Goal(Axis.DISTANCE, distanceMeters = targetDistanceMeters ?: return null)
            else -> return null
        }
    val final = if (kind == JourneyKind.HOLD) fixed else journeyGoal ?: return null
    return Triple(kind, fixed, final)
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
