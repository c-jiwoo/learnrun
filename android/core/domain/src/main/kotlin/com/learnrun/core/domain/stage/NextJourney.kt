package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JourneyEnding
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 다음 목표 정하기 입력(stage-interfaces §2, FR-039·040). [fixedGoal]은 고정값만 담은 목표
 * (`Goal(DURATION, durationMs)` 또는 `Goal(DISTANCE, distanceMeters)`), [finalTarget]은 같은 축의 최종 목표
 * (`Goal(DURATION, 고정 시간, 목표 거리)` 또는 `Goal(DISTANCE, 고정 거리, 목표 기록)`)이며 비우면 최종 목표 없음이다.
 * [measurementId]는 긴 휴식 뒤 다시 잰 측정이다. 있으면 측정 규칙(× 0.9·버티기 조건)으로 1단계를 정한다.
 */
data class NextGoalInput(
    val axis: Axis,
    val fixedGoal: Goal,
    val finalTarget: Goal? = null,
    val measurementId: Id? = null,
) {
    /** 여정 규칙이 읽는 프로필 모양(시간 고정 = 고정 시간 + 목표 거리, 거리 고정 = 고정 거리 + 목표 기록). */
    fun target(): ProfileStageTarget {
        if (axis != Axis.DURATION && axis != Axis.DISTANCE) invalid("axis")
        if (fixedGoal.axis != axis) invalid("fixedGoal.axis")
        if (finalTarget != null && finalTarget.axis != axis) invalid("finalTarget.axis")
        val goal =
            if (axis == Axis.DURATION) {
                Goal(
                    Axis.DURATION,
                    durationMs = fixedGoal.durationMs ?: invalid("fixedGoal.durationMs"),
                    distanceMeters = finalTarget?.distanceMeters,
                )
            } else {
                Goal(
                    Axis.DISTANCE,
                    distanceMeters = fixedGoal.distanceMeters ?: invalid("fixedGoal.distanceMeters"),
                    targetTimeMs = finalTarget?.targetTimeMs,
                )
            }
        return ProfileStageTarget(axis, goal, null)
    }

    private fun invalid(field: String): Nothing = throw JourneyValidationException(ValidationCodes.INVALID_FORMAT, field)
}

/**
 * 004 다음 목표 정하기 저장 port(stage-interfaces §2). 구현은 core/data `StageRepositoryImpl`이며 feature/stage
 * `PreviewNextJourney`·`StartNextJourney`가 부른다. 다음 목표 대기가 아니면 `Validation(NOT_AWAITING_NEXT_GOAL)`이다.
 */
interface NextJourneyRepository {
    /**
     * 지금 여정의 기본 입력. 버티기를 끝냈으면 프로필 고정값·최종 목표의 늘리기·줄이기이고,
     * 늘리기·줄이기를 끝냈으면 최종 목표를 이룬 것이라 지금 고정값만 채우고 최종 목표는 비운다(FR-039, 2026-11-09).
     */
    suspend fun defaultNextGoal(): DomainResult<NextGoalInput>

    suspend fun previewNextJourney(input: NextGoalInput): DomainResult<JourneyPreview>

    /**
     * "시작" 확정. 같은 입력으로 미리보기를 다시 계산해 [journeyGoal](중간 목표가 필요할 때 고른 값, null이면 기본 선택)을 검사하고
     * 001 Journey 종료·생성, 여정, StageState, 교체 이력(NEXT_JOURNEY), 바뀐 프로필 값을 한 트랜잭션에 저장한다.
     */
    suspend fun startNextJourney(
        input: NextGoalInput,
        journeyGoal: Goal? = null,
    ): DomainResult<Unit>
}

/** [NextJourneyRule.start] 결과. 저장소가 한 트랜잭션에 저장한다. */
data class NextJourneyStart(
    val ladder: StageLadder,
    val journey: Journey,
    val ending: JourneyEnding?,
    val history: LadderReplacementHistory,
    val state: StageState,
    // 여정 축·고정값·최종 목표가 지금 프로필과 다르면 저장할 프로필 축·목표. 같으면 null이다.
    val profileGoal: AppliedProfileGoal?,
)

/**
 * 다음 목표 정하기 규칙(FR-039·040, research §8·§9). 근거는 지금 여정 마지막 단계를 깬 run이고, 긴 휴식 뒤 다시 쟀으면 그 측정이다.
 * 1단계·단계 수·중간 목표 후보는 [JourneyRules.nextJourney](측정이면 [JourneyRules.firstJourney])로 구한다.
 */
class NextJourneyRule(
    private val calculator: LadderCalculator = LadderCalculator(),
    private val journeyRules: JourneyRules = DefaultJourneyRules(calculator = calculator),
) {
    /** 저장된 여정 근거. [clearedRun]은 마지막 단계를 깬 도전, [measurement]는 입력의 측정(또는 깬 run이 없을 때의 적용 측정)이다. */
    data class Basis(
        val clearedRun: RunRecord?,
        val measurement: MeasurementResult?,
        val measurementRun: RunRecord?,
    )

    /** 다음 목표 대기(지금 여정의 마지막 단계)인지. */
    fun awaiting(
        state: StageState,
        ladder: StageLadder,
    ): Boolean =
        ladder.isJourney && ladder.id == state.ladderId && ladder.userId == state.userId &&
            state.currentStageNumber == ladder.maxStageNumber

    fun defaultInput(
        ladder: StageLadder,
        profile: UserProfile,
    ): NextGoalInput {
        if (ladder.kind == JourneyKind.HOLD) {
            // 버티기를 끝냈으면 프로필 고정값의 늘리기·줄이기다(FR-036·039).
            val goal = AppliedProfileGoal.forJourney(requireNotNull(ProfileStageTarget.of(profile))).goal!!
            return if (goal.axis == Axis.DURATION) {
                NextGoalInput(
                    Axis.DURATION,
                    Goal(Axis.DURATION, durationMs = goal.durationMs),
                    goal.distanceMeters?.let { goal },
                )
            } else {
                NextGoalInput(
                    Axis.DISTANCE,
                    Goal(Axis.DISTANCE, distanceMeters = goal.distanceMeters),
                    goal.targetTimeMs?.let { goal },
                )
            }
        }
        // 늘리기·줄이기 여정을 끝까지 깼으면 최종 목표를 이미 이뤘다(목표 하나로 합치기, 2026-11-09).
        // 고정값만 채우고 최종 목표 칸은 비워 새 목표를 받는다.
        return if (ladder.axis == Axis.DURATION) {
            NextGoalInput(Axis.DURATION, Goal(Axis.DURATION, durationMs = requireNotNull(ladder.fixedDurationMs)))
        } else {
            NextGoalInput(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = requireNotNull(ladder.targetDistanceMeters)))
        }
    }

    /** 미리보기. 입력이 규칙에 맞지 않으면 [JourneyValidationException]이다. */
    fun preview(
        ladder: StageLadder,
        basis: Basis,
        input: NextGoalInput,
    ): JourneyPreview {
        val target = input.target()
        val measurement = basis.measurement
        return when {
            input.measurementId != null || basis.clearedRun == null -> {
                val measured = measurement ?: throw JourneyValidationException(ValidationCodes.REQUIRED, "measurementId")
                journeyRules.firstJourney(measured, target)
            }

            else -> {
                journeyRules.nextJourney(ladder, basis.clearedRun, target)
            }
        }
    }

    fun start(
        state: StageState,
        ladder: StageLadder,
        previousJourney: Journey?,
        basis: Basis,
        input: NextGoalInput,
        journeyGoal: Goal?,
        profile: UserProfile,
        clock: Clock,
    ): NextJourneyStart {
        val now = clock.now()
        val owner = state.userId
        val solved = preview(ladder, basis, input)
        val chosen = journeyRules.selectJourneyGoal(solved, journeyGoal ?: solved.defaultIntermediate)
        // 늘리기·줄이기는 정한 여정 목표가 곧 프로필 최종 목표다(목표 하나로 합치기, FR-039, 2026-11-09).
        // 버티기 중간 목표는 고정값과 다른 값이라 여정에만 두고 프로필에는 입력한 고정값·최종 목표를 그대로 둔다.
        val target =
            if (chosen.kind == JourneyKind.HOLD) {
                input.target()
            } else {
                NextGoalInput(input.axis, input.fixedGoal, chosen.finalTarget).target()
            }
        val profileGoal = AppliedProfileGoal.forJourney(target)
        // 입력에 측정을 주었거나 깬 run이 없으면 측정 근거다(긴 휴식 뒤 다시 잰 경우).
        val measured = (input.measurementId != null || basis.clearedRun == null).let { if (it) basis.measurement else null }
        val referenceRunId = basis.clearedRun?.takeIf { measured == null }?.id ?: requireNotNull(measured).runId
        val profileChangeId = LadderIds.profileChangeId(ladder.id, target)
        val next =
            calculator.createJourney(
                plan = chosen.plan,
                source = LadderSource.NEXT_JOURNEY,
                previous = ladder,
                finalTarget = chosen.finalTarget,
                intermediateGoal = chosen.intermediateGoal,
                basis =
                    LadderBasis(
                        userId = owner,
                        basisRunId = referenceRunId,
                        basisMeasurementId = measured?.id,
                        profileChangeId = profileChangeId,
                    ),
                clock = clock,
                appliedProfileGoal = profileGoal,
            )
        val step = requireNotNull(calculator.stepAt(next, 1))
        val journey =
            Journey(
                id = requireNotNull(next.journeyId),
                userId = owner,
                kind = chosen.kind,
                axis = next.axis,
                fixedGoal = chosen.fixedGoal,
                // 001 Journey는 버티기 finalGoal을 고정값으로 둔다. 중간 목표는 사다리 journeyGoal에만 있다.
                finalGoal = if (chosen.kind == JourneyKind.HOLD) chosen.fixedGoal else chosen.journeyGoal,
                ladderId = next.id,
                stageCount = next.maxStageNumber,
                // data-model §1: NEXT_JOURNEY = PREVIOUS_JOURNEY, 긴 휴식 뒤 다시 쟀으면 MEASUREMENT.
                startBasis = if (measured != null) JourneyStartBasis.MEASUREMENT else JourneyStartBasis.PREVIOUS_JOURNEY,
                startBasisId = measured?.id ?: previousJourney?.id ?: ladder.journeyId,
                startedAt = now,
                endedAt = null,
                endReason = null,
            )
        require(journey.validate() is DomainResult.Success) { "Invalid next journey" }
        val history =
            LadderReplacementHistory(
                id = LadderIds.replacementHistoryId(ladder.id, next.id),
                userId = owner,
                previousLadderId = ladder.id,
                newLadderId = next.id,
                reason = LadderReplacementReason.NEXT_JOURNEY,
                referenceRunId = referenceRunId,
                goalChangeReservationId = null,
                selectedAt = now,
                appliedAt = now,
                appliedWeek = WeekCalendar.weekOf(now, clock.zoneId()),
                previousLastStageNumber = state.currentStageNumber,
                newStartStageNumber = next.firstStageNumber,
                newAxis = next.axis,
                newGoal = next.firstStageGoal,
                profileChangeId = profileChangeId,
                previousJourneyId = ladder.journeyId,
                newJourneyId = journey.id,
                newJourneyKind = journey.kind,
                referenceMeasurementId = measured?.id,
            )
        require(history.validate() is DomainResult.Success) { "Invalid next journey history" }
        val currentProfile = ProfileStageTarget.of(profile)?.let { AppliedProfileGoal.forJourney(it) }
        return NextJourneyStart(
            ladder = next,
            journey = journey,
            ending = ladder.journeyId?.let { JourneyEnding(it, now, JourneyEndReason.NEXT_JOURNEY) },
            history = history,
            state =
                state.copy(
                    currentStageNumber = 1,
                    reachedAt = now,
                    axis = next.axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = next.id,
                    firstStageNumber = 1,
                    firstStageGoal = next.firstStageGoal,
                    // 측정 근거면 그 측정이 새 적용 측정이다(data-model §3).
                    assessmentId = measured?.id ?: state.assessmentId,
                    journeyId = journey.id,
                    journeyKind = journey.kind,
                ),
            profileGoal = profileGoal.takeIf { it != currentProfile },
        )
    }
}
