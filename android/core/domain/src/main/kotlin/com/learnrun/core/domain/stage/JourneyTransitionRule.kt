package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JourneyEnding
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementDecision
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageLadder
import java.time.Instant

/**
 * 조회·출발 준비 경계의 여정 전환(research §8, FR-003·034·035·042). 이전 `LadderReplacementRule`의 교체 계획을 대신한다.
 *
 * 1. 이전 버전이 남긴 AXIS·GOAL·주간 빈도 대기 예약을 `effectiveOn`과 예약 당시 시간대로 적용한 프로필을 만든다.
 * 2. 남아 있는 재측정 교체 예약(RESERVED)은 적용하지 않고 CANCELLED로 정리한다(research §16).
 * 3. 프로필의 여정 축·고정값·최종 목표가 지금 여정과 다르면 §9 규칙으로 목표 변경 여정을 만들고 지금 여정을 끝낸다.
 *    주간 빈도만 바뀌었으면 여정을 바꾸지 않는다. 체중 줄이기는 최종 목표 없는 시간 고정 30분으로 보고 고정값만 견준다.
 *
 * 다음 목표 정하기·재측정 새 여정 수락·첫 측정은 이 함수가 아니라 각 "시작"·수락 트랜잭션에서 만든다.
 * `stage-1.x` 사다리를 쓰는 상태는 기존 계정 처리(FR-043)가 맡으므로 여기서는 여정을 만들지 않는다.
 * 저장과 출발 성공 여부는 호출 측이 맡으며 주간 안내·달리기 기록은 건드리지 않는다.
 */
class JourneyTransitionRule(
    private val calculator: LadderCalculator = LadderCalculator(),
    private val journeyRules: JourneyRules = DefaultJourneyRules(calculator = calculator),
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
) {
    fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        context: ReplacementPreparationContext,
    ): ReplacementDecision {
        val unchanged = ReplacementDecision(context.profile, context.goalChanges, reservations)
        return try {
            // 한 번의 평가 안에서 시각이 바뀌어도 적용일과 이력 시각은 같아야 한다.
            val now = clock.now()
            val zone = clock.zoneId()
            val fixedClock =
                object : Clock {
                    override fun now() = now

                    override fun zoneId() = zone
                }
            plan(state, reservations, fixedClock, context)
        } catch (failure: MissingInput) {
            unchanged.copy(failure = failure.reason)
        } catch (failure: JourneyValidationException) {
            // 근거 기록 값으로 1단계를 풀 수 없으면 근거 부족, 프로필 고정값이 범위 밖이면 입력 오류다.
            unchanged.copy(
                failure =
                    if (failure.error.field?.startsWith("basis") ==
                        true
                    ) {
                        ReplacementFailure.INSUFFICIENT_BASIS
                    } else {
                        ReplacementFailure.INVALID_INPUT
                    },
            )
        } catch (_: IllegalArgumentException) {
            unchanged.copy(failure = ReplacementFailure.INVALID_INPUT)
        } catch (_: ArithmeticException) {
            unchanged.copy(failure = ReplacementFailure.INVALID_INPUT)
        }
    }

    private fun plan(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        context: ReplacementPreparationContext,
    ): ReplacementDecision {
        val now = clock.now()
        val owner = context.profile.userId
        val due =
            context.goalChanges
                .filter {
                    it.userId == owner && it.status == GoalChangeStatus.PENDING &&
                        !now.atZone(it.zoneId).toLocalDate().isBefore(it.effectiveOn)
                }.sortedWith(compareBy({ it.effectiveOn }, { it.changedAt }, { it.id.toString() }))
        require(due.all { it.validate() is DomainResult.Success }) { "Invalid goal change reservation" }
        // AXIS·GOAL 중간 상태 대신 같은 경계에서 모두 적용한 프로필을 검증한다.
        val profile =
            due.fold(context.profile, ::applyChange).let {
                if (it.axis !=
                    Axis.RECORD
                ) {
                    it.copy(targetDistanceMeters = null)
                } else {
                    it
                }
            }
        require(profile.validate(now.atZone(clock.zoneId()).year) is DomainResult.Success) { "Invalid effective profile" }
        // 재측정 교체 예약은 더 쓰지 않는다. 이전 버전이 남긴 RESERVED 행은 적용하지 않고 취소로 닫는다.
        val cleaned =
            reservations.map {
                if (it.userId == owner &&
                    it.status == LadderReservationStatus.RESERVED
                ) {
                    it.copy(status = LadderReservationStatus.CANCELLED)
                } else {
                    it
                }
            }
        val result =
            ReplacementDecision(
                profile,
                context.goalChanges.map { if (it in due) it.copy(status = GoalChangeStatus.APPLIED, appliedAt = now) else it },
                cleaned,
            )
        if (state == null) return result
        require(state.userId == owner)
        val saved = context.ladder ?: missing(ReplacementFailure.MISSING_LADDER)
        require(saved.userId == owner && saved.id == state.ladderId)
        require(calculator.stepAt(saved, state.currentStageNumber) != null)
        if (!saved.isJourney) return result
        val target = requireNotNull(ProfileStageTarget.of(profile)) { "A stage profile requires an axis" }
        if (sameJourney(saved, target, weight = profile.axis == Axis.WEIGHT)) return result

        val basis = basisOf(state, context, now)
        val journeyProfile = AppliedProfileGoal.forJourney(target, config)
        val journeyTarget = ProfileStageTarget(journeyProfile.axis, journeyProfile.goal, null)
        // 목표 변경은 고르는 화면 없이 기본 여정 목표로 만든다. 늘리기·줄이기는 그 값이 사다리 최종 목표가 된다(FR-010, 2026-11-09).
        val preview =
            journeyRules.selectJourneyGoal(
                journeyRules.goalChangeJourney(
                    basis.journeyBasis,
                    hasDoneFixedValue = hasDone(context.runs, owner, journeyProfile, now),
                    target = journeyTarget,
                ),
                null,
            )
        val change = due.lastOrNull { it.field != GoalChangeField.WEEKLY_FREQUENCY }
        val ladder =
            calculator.createJourney(
                plan = preview.plan,
                source = LadderSource.GOAL_CHANGE,
                previous = saved,
                finalTarget = preview.finalTarget,
                intermediateGoal = preview.intermediateGoal,
                basis =
                    LadderBasis(
                        owner,
                        goalChangeReservationId = change?.id,
                        basisRunId = basis.runId,
                        basisMeasurementId = basis.measurement?.id,
                        profileChangeId = if (change == null) LadderIds.profileChangeId(saved.id, journeyTarget) else null,
                    ),
                clock = clock,
                appliedProfileGoal = journeyProfile,
            )
        val step = requireNotNull(calculator.stepAt(ladder, 1))
        val journey =
            Journey(
                id = requireNotNull(ladder.journeyId),
                userId = owner,
                kind = preview.kind,
                axis = ladder.axis,
                fixedGoal = preview.fixedGoal,
                // 001 Journey는 버티기 finalGoal을 고정값으로 둔다. 중간 목표는 사다리 journeyGoal에만 있다.
                finalGoal = if (preview.kind == JourneyKind.HOLD) preview.fixedGoal else preview.journeyGoal,
                ladderId = ladder.id,
                stageCount = ladder.maxStageNumber,
                startBasis = JourneyStartBasis.GOAL_CHANGE,
                // 001 data-model: 목표 변경은 기준 run id, 없으면 측정 id.
                startBasisId = basis.run?.id ?: basis.measurement?.id,
                startedAt = now,
                endedAt = null,
                endReason = null,
            )
        require(journey.validate() is DomainResult.Success) { "Invalid goal change journey" }
        val history =
            LadderReplacementHistory(
                id = LadderIds.replacementHistoryId(saved.id, ladder.id),
                userId = owner,
                previousLadderId = saved.id,
                newLadderId = ladder.id,
                reason = LadderReplacementReason.GOAL_CHANGE,
                referenceRunId = basis.runId,
                goalChangeReservationId = ladder.goalChangeReservationId,
                selectedAt = change?.changedAt ?: now,
                appliedAt = now,
                appliedWeek = WeekCalendar.weekOf(now, clock.zoneId()),
                previousLastStageNumber = state.currentStageNumber,
                newStartStageNumber = ladder.firstStageNumber,
                newAxis = ladder.axis,
                newGoal = ladder.firstStageGoal,
                profileChangeId = ladder.profileChangeId,
                previousJourneyId = saved.journeyId,
                newJourneyId = journey.id,
                newJourneyKind = journey.kind,
                referenceMeasurementId = basis.measurement?.id,
            )
        require(history.validate() is DomainResult.Success) { "Invalid goal change history" }
        return result.copy(
            ladder = ladder,
            journey = journey,
            endedJourney = saved.journeyId?.let { JourneyEnding(it, now, JourneyEndReason.GOAL_CHANGE) },
            replacement = history,
            stageState =
                state.copy(
                    currentStageNumber = ladder.firstStageNumber,
                    reachedAt = now,
                    axis = ladder.axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = ladder.firstStageNumber,
                    firstStageGoal = ladder.firstStageGoal,
                    journeyId = journey.id,
                    journeyKind = journey.kind,
                ),
        )
    }

    private fun applyChange(
        profile: UserProfile,
        change: GoalChangeReservation,
    ): UserProfile =
        when (val value = change.newValue) {
            is GoalChangeValue.AxisValue -> {
                profile.copy(axis = value.axis)
            }

            is GoalChangeValue.GoalValue -> {
                profile.copy(
                    goal = value.goal,
                    targetDistanceMeters = value.goal.distanceMeters.takeIf { value.goal.axis == Axis.RECORD },
                )
            }

            is GoalChangeValue.WeeklyFrequency -> {
                profile.copy(weeklyFrequency = value.count)
            }
        }

    /**
     * 지금 여정의 축·고정값·최종 목표가 프로필과 같은지(FR-042). 최종 목표는 여정을 만들 때처럼 FR-010 범위로 자른 값으로 견준다.
     * 체중 줄이기는 시간 고정 30분으로 보고 최종 목표는 보지 않는다. 지금 여정이 이미 시간 고정 30분이면 그대로 둔다.
     */
    private fun sameJourney(
        saved: StageLadder,
        target: ProfileStageTarget,
        weight: Boolean,
    ): Boolean {
        val profile = requireNotNull(AppliedProfileGoal.forJourney(target, config).goal)
        if (profile.axis != saved.axis) return false
        // 2026-11-09부터 늘리기·줄이기 사다리의 최종 목표는 고른 여정 목표라 프로필 최종 목표와 다를 수 있다.
        // 사다리를 만들 때 남긴 프로필 목표가 지금 프로필과 같으면 같은 여정이다.
        if (saved.appliedProfileGoal?.goal == profile) return true
        return when (saved.axis) {
            Axis.DURATION -> {
                val fixed = profile.durationMs
                fixed == saved.fixedDurationMs &&
                    (
                        weight ||
                            profile.distanceMeters?.let { journeyRules.clampToLimits(profile)?.distanceMeters } ==
                            saved.finalTargetDistanceMeters
                    )
            }

            Axis.DISTANCE -> {
                profile.distanceMeters == saved.targetDistanceMeters &&
                    profile.targetTimeMs?.let { journeyRules.clampToLimits(profile)?.targetTimeMs } == saved.finalTargetRecordMs
            }

            else -> {
                false
            }
        }
    }

    private class Basis(
        val run: RunRecord? = null,
        val measurement: MeasurementResult? = null,
    ) {
        val runId get() = run?.id ?: requireNotNull(measurement).runId

        val journeyBasis: JourneyBasis
            get() = run?.let { JourneyBasis.Run(it) } ?: JourneyBasis.Measurement(requireNotNull(measurement))
    }

    /**
     * 지금 실력의 근거(research §9). 여정과 관계없이 가장 최근 통과한 기록 도전이고, 최근 순서는 판정 도착 시각이 아니라
     * `tracking.endedAt`(같으면 id)다. 없으면 마지막 적용 측정(`StageState.assessmentId`)이며 더 오래된 측정으로 대신하지 않는다.
     */
    private fun basisOf(
        state: StageState,
        context: ReplacementPreparationContext,
        now: Instant,
    ): Basis {
        context.runs
            .filter {
                it.userId == state.userId && it.kind == RunKind.CHALLENGE && it.judgement.status == JudgementStatus.PASSED &&
                    it.tracking.endedAt?.let { end -> !end.isAfter(now) } == true &&
                    it.judgement.finalizedAt?.isAfter(now) != true
            }.maxWithOrNull(compareBy({ it.tracking.endedAt }, { it.id.toString() }))
            ?.let { return Basis(run = it) }
        val measurement =
            context.measurements.firstOrNull {
                it.id == state.assessmentId && it.userId == state.userId && it.valid && it.validate() is DomainResult.Success &&
                    !it.measuredAt.isAfter(now)
            } ?: missing(ReplacementFailure.MISSING_APPLIED_MEASUREMENT)
        return Basis(measurement = measurement)
    }

    /**
     * 새 고정값을 쉬지 않고 달려 본 기록이 있는지(research §9). 시간 고정 T면 최대 연속 이동 시간 ≥ T,
     * 거리 고정 D면 연속 이동 거리 ≥ D인 끝난 기록이 하나라도 있으면 해 본 것으로 본다.
     * 연속 값을 저장하지 않은 기록은 `JourneyRules`의 근거 계산과 같이 전체 이동 값·평균 페이스로 대신한다.
     */
    private fun hasDone(
        runs: List<RunRecord>,
        owner: Id,
        profile: AppliedProfileGoal,
        now: Instant,
    ): Boolean {
        val goal = requireNotNull(profile.goal)
        return runs.any { run ->
            val tracking = run.tracking
            run.userId == owner && tracking.endedAt?.let { !it.isAfter(now) } == true && tracking.movingMs > 0L &&
                tracking.distanceMeters > 0.0 &&
                when (profile.axis) {
                    Axis.DURATION -> (tracking.maxContinuousMovingMs ?: tracking.movingMs) >= requireNotNull(goal.durationMs)
                    else -> continuousDistance(tracking) >= requireNotNull(goal.distanceMeters) - config.tolerance
                }
        }
    }

    private fun continuousDistance(tracking: Tracking): Double =
        tracking.maxContinuousDistanceMeters ?: run {
            val continuousMs = tracking.maxContinuousMovingMs ?: tracking.movingMs
            if (continuousMs == tracking.movingMs) tracking.distanceMeters else tracking.distanceMeters * continuousMs / tracking.movingMs
        }

    private class MissingInput(
        val reason: ReplacementFailure,
    ) : RuntimeException()

    private fun missing(reason: ReplacementFailure): Nothing = throw MissingInput(reason)
}
