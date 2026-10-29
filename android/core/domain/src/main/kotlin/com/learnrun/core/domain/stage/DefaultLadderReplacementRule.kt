package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.PendingReplacement
import com.learnrun.core.domain.stage.model.ReplacementDecision
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageLadder
import java.time.Instant
import kotlin.math.roundToLong

/** FR-003·008·032~034. 저장과 출발 성공 여부는 호출 측이 맡으며 주간 안내·달리기 기록은 건드리지 않는다. */
class DefaultLadderReplacementRule(
    private val calculator: LadderCalculator = LadderCalculator(),
) : LadderReplacementRule {
    override fun checkReservation(
        reservation: LadderReservation,
        effectiveAxis: Axis,
        effectiveGoal: Goal?,
        targetDistanceMeters: Double?,
    ): ReservationCheck {
        if (reservation.axis != effectiveAxis || effectiveAxis == Axis.WEIGHT) return ReservationCheck.Cancel
        val reservedDistance =
            if (reservation.axis ==
                Axis.RECORD
            ) {
                reservation.goal?.distanceMeters ?: reservation.recommendedFirstGoal.distanceMeters
            } else {
                null
            }
        return if (
            canonical(reservation.axis, reservation.goal, reservedDistance, reservation.userId) ==
            canonical(effectiveAxis, effectiveGoal, targetDistanceMeters, reservation.userId)
        ) {
            ReservationCheck.Keep
        } else {
            ReservationCheck.Cancel
        }
    }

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
            due
                .fold(context.profile) { profile, change ->
                    when (val value = change.newValue) {
                        is GoalChangeValue.AxisValue -> {
                            profile.copy(axis = value.axis)
                        }

                        is GoalChangeValue.GoalValue -> {
                            profile.copy(
                                goal = value.goal,
                                targetDistanceMeters =
                                    value.goal.distanceMeters.takeIf {
                                        value.goal.axis ==
                                            Axis.RECORD
                                    },
                            )
                        }

                        is GoalChangeValue.WeeklyFrequency -> {
                            profile.copy(weeklyFrequency = value.count)
                        }
                    }
                }.let { if (it.axis != Axis.RECORD) it.copy(targetDistanceMeters = null) else it }
        require(profile.validate(now.atZone(clock.zoneId()).year) is DomainResult.Success) { "Invalid effective profile" }
        var result =
            ReplacementDecision(
                profile,
                context.goalChanges.map { if (it in due) it.copy(status = GoalChangeStatus.APPLIED, appliedAt = now) else it },
                reservations,
            )
        if (state == null) return result
        require(state.userId == owner)
        val saved = context.ladder ?: missing(ReplacementFailure.MISSING_LADDER)
        require(saved.userId == owner && saved.id == state.ladderId)
        require(calculator.stepAt(saved, state.currentStageNumber) != null)
        // 체중 줄이기 프로필은 목표 없는 이어 달리는 시간 사다리로 읽는다(ProfileStageTarget).
        val effectiveGoal = canonical(profile)
        val axis = effectiveGoal.axis
        var cancelled = false
        val checked =
            reservations.map { reservation ->
                if (reservation.userId == owner && reservation.status == LadderReservationStatus.RESERVED &&
                    checkReservation(reservation, axis, effectiveGoal.goal, effectiveGoal.targetDistanceMeters) == ReservationCheck.Cancel
                ) {
                    cancelled = true
                    reservation.copy(status = LadderReservationStatus.CANCELLED)
                } else {
                    reservation
                }
            }
        val selected =
            checked
                .filter {
                    it.userId == owner && it.status == LadderReservationStatus.RESERVED &&
                        it.choice in setOf(LadderChoice.DEFAULT, LadderChoice.EASIER) &&
                        it.validate() is DomainResult.Success && it.selectedAt?.let { at -> !at.isAfter(now) } == true
                }.sortedWith(compareByDescending<LadderReservation> { it.selectedAt }.thenByDescending { it.id.toString() })
                .firstOrNull { reservation ->
                    val measurement =
                        context.measurements.firstOrNull { it.id == reservation.measurementId && it.userId == owner }
                            ?: missing(ReplacementFailure.MISSING_APPLIED_MEASUREMENT)
                    measurement.valid && measurement.validate() is DomainResult.Success && !measurement.measuredAt.isAfter(now)
                }
        result = result.copy(reservations = checked, reselectionRequired = cancelled)
        if (selected != null) {
            val firstGoal = requireNotNull(selected.selectedFirstGoal)
            val preview = PendingReplacement(Math.addExact(state.currentStageNumber, 1), firstGoal, selected.recommendedPace)
            if (!context.applyReassessment) return result.copy(pendingReplacement = preview)
            val measurement = context.measurements.first { it.id == selected.measurementId && it.userId == owner && it.valid }
            val ladder =
                calculator.create(
                    LadderSource.REASSESSMENT,
                    axis,
                    effectiveGoal.targetDistanceMeters,
                    firstGoal,
                    selected.recommendedPace,
                    preview.newLadderStartStage,
                    LadderBasis(
                        owner,
                        ladderReservationId = selected.id,
                        basisRunId = measurement.runId,
                        basisMeasurementId = measurement.id,
                    ),
                    clock,
                    effectiveGoal,
                )
            require(ladder.firstStageGoal == firstGoal) { "Selected reassessment goal must already be within the stage bounds" }
            val applied =
                checked.map {
                    when {
                        it.userId == owner && it.id == selected.id -> {
                            it.copy(
                                status = LadderReservationStatus.APPLIED,
                                appliedLadderId = ladder.id,
                                startStageNumber = ladder.firstStageNumber,
                                appliedAt = now,
                                appliedWeek = WeekCalendar.weekOf(now, clock.zoneId()),
                            )
                        }

                        it.userId == owner && it.status == LadderReservationStatus.RESERVED -> {
                            it.copy(status = LadderReservationStatus.CANCELLED)
                        }

                        else -> {
                            it
                        }
                    }
                }
            return replace(
                result.copy(reservations = applied),
                state,
                ladder,
                selected.selectedAt!!,
                measurement.runId,
                measurement.id,
                clock,
            )
        }
        val previous = appliedGoal(saved, reservations, context)
        if (previous == effectiveGoal) return result
        val basis = goalChangeBasis(state, context, now)
        require(basis.run.tracking.movingMs >= 0L)
        require(
            basis.run.tracking.distanceMeters
                .isFinite() && basis.run.tracking.distanceMeters >= 0.0,
        )
        val pace =
            basis.run.tracking.averagePaceSecPerKm ?: basis.measurement?.comfortablePaceSecPerKm
                ?: missing(ReplacementFailure.MISSING_BASIS_PACE)
        require(pace.isFinite() && pace > 0.0)
        val config = StageRuleConfig.DEFAULT
        val range =
            PaceRange(
                maxOf(config.recordPaceFloorSecPerKm, pace - config.replacementPaceHalfWidthSecPerKm),
                maxOf(config.recordPaceFloorSecPerKm, pace + config.replacementPaceHalfWidthSecPerKm),
            )
        val change = due.lastOrNull { it.field != GoalChangeField.WEEKLY_FREQUENCY }
        val ladder =
            calculator.create(
                LadderSource.GOAL_CHANGE,
                axis,
                effectiveGoal.targetDistanceMeters,
                firstGoal(axis, effectiveGoal.targetDistanceMeters, basis.run, pace),
                range,
                Math.addExact(state.currentStageNumber, 1),
                LadderBasis(
                    owner,
                    goalChangeReservationId = change?.id,
                    basisRunId = basis.run.id,
                    basisMeasurementId = basis.measurement?.id,
                    profileChangeId = if (change == null) LadderIds.profileChangeId(saved.id, effectiveGoal) else null,
                ),
                clock,
                effectiveGoal,
            )
        return replace(result, state, ladder, change?.changedAt ?: now, basis.run.id, state.assessmentId, clock)
    }

    private fun appliedGoal(
        saved: StageLadder,
        reservations: List<LadderReservation>,
        context: ReplacementPreparationContext,
    ): AppliedProfileGoal {
        saved.appliedProfileGoal?.let { return canonical(it.axis, it.goal, it.targetDistanceMeters, saved.userId) }
        val origin =
            reservations.firstOrNull {
                it.userId == saved.userId && it.id == saved.ladderReservationId && it.status == LadderReservationStatus.APPLIED &&
                    it.appliedLadderId == saved.id
            }
        if (origin != null) {
            val distance =
                if (origin.axis ==
                    Axis.RECORD
                ) {
                    origin.goal?.distanceMeters ?: origin.recommendedFirstGoal.distanceMeters
                } else {
                    null
                }
            return canonical(origin.axis, origin.goal, distance, saved.userId)
        }
        val legacy =
            context.goalChanges.firstOrNull {
                it.userId == saved.userId && it.id == saved.goalChangeReservationId && it.status == GoalChangeStatus.APPLIED
            }
        val goal =
            (legacy?.newValue as? GoalChangeValue.GoalValue)?.goal ?: legacy?.let { change ->
                context.goalChanges
                    .filter {
                        it.userId == saved.userId && it.status == GoalChangeStatus.APPLIED && it.appliedAt == change.appliedAt &&
                            (it.newValue as? GoalChangeValue.GoalValue)?.goal?.axis == saved.axis
                    }.maxWithOrNull(compareBy({ it.changedAt }, { it.id.toString() }))
                    ?.let { (it.newValue as GoalChangeValue.GoalValue).goal }
            }
        if (goal != null) return canonical(saved.axis, goal, goal.distanceMeters.takeIf { saved.axis == Axis.RECORD }, saved.userId)
        missing(ReplacementFailure.MISSING_APPLIED_PROFILE_GOAL)
    }

    private data class Basis(
        val run: RunRecord,
        val measurement: MeasurementResult? = null,
    )

    private fun goalChangeBasis(
        state: StageState,
        context: ReplacementPreparationContext,
        now: Instant,
    ): Basis {
        val runs = context.runs.filter { it.userId == state.userId && it.tracking.endedAt?.let { end -> !end.isAfter(now) } == true }
        runs
            .filter {
                it.kind == RunKind.CHALLENGE && it.judgement.status == JudgementStatus.PASSED &&
                    it.judgement.finalizedAt?.isAfter(now) != true
            }.maxWithOrNull(compareBy({ it.tracking.endedAt }, { it.id.toString() }))
            ?.let { return Basis(it) }
        val measurement =
            context.measurements.firstOrNull {
                it.id == state.assessmentId && it.userId == state.userId && it.valid && it.validate() is DomainResult.Success &&
                    !it.measuredAt.isAfter(now)
            } ?: missing(ReplacementFailure.MISSING_APPLIED_MEASUREMENT)
        val run =
            runs.firstOrNull { it.id == measurement.runId && it.kind == RunKind.ASSESSMENT }
                ?: missing(ReplacementFailure.MISSING_BASIS_RUN)
        return Basis(run, measurement)
    }

    private fun firstGoal(
        axis: Axis,
        distance: Double?,
        run: RunRecord,
        pace: Double,
    ): Goal =
        when (axis) {
            Axis.DURATION -> {
                Goal(axis, durationMs = run.tracking.movingMs)
            }

            Axis.DISTANCE -> {
                Goal(axis, distanceMeters = run.tracking.distanceMeters)
            }

            Axis.RECORD -> {
                val target = requireNotNull(distance)
                val actual =
                    run.report?.targetDistanceMeasurement?.takeIf {
                        it.runId == run.id && it.targetDistanceMeters == target && it.validate() is DomainResult.Success
                    }
                val time =
                    actual?.movingMs ?: (pace * target).also { require(it.isFinite() && it < Long.MAX_VALUE.toDouble()) }.roundToLong()
                Goal(axis, distanceMeters = target, targetTimeMs = time)
            }

            Axis.WEIGHT -> {
                throw IllegalArgumentException("WEIGHT is not a running stage axis")
            }
        }

    private fun replace(
        result: ReplacementDecision,
        before: StageState,
        ladder: StageLadder,
        selectedAt: Instant,
        referenceRunId: Id,
        assessmentId: Id,
        clock: Clock,
    ): ReplacementDecision {
        val step = requireNotNull(calculator.stepAt(ladder, ladder.firstStageNumber))
        val history =
            LadderReplacementHistory(
                LadderIds.replacementHistoryId(before.ladderId, ladder.id),
                before.userId,
                before.ladderId,
                ladder.id,
                if (ladder.source ==
                    LadderSource.REASSESSMENT
                ) {
                    LadderReplacementReason.REASSESSMENT
                } else {
                    LadderReplacementReason.GOAL_CHANGE
                },
                referenceRunId,
                ladder.goalChangeReservationId,
                selectedAt,
                clock.now(),
                WeekCalendar.weekOf(clock.now(), clock.zoneId()),
                before.currentStageNumber,
                ladder.firstStageNumber,
                ladder.axis,
                ladder.firstStageGoal,
                ladder.profileChangeId,
            )
        require(history.validate() is DomainResult.Success)
        return result.copy(
            ladder = ladder,
            replacement = history,
            stageState =
                before.copy(
                    currentStageNumber = ladder.firstStageNumber,
                    reachedAt = clock.now(),
                    axis = ladder.axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = ladder.firstStageNumber,
                    firstStageGoal = ladder.firstStageGoal,
                    assessmentId = assessmentId,
                ),
        )
    }

    private fun canonical(profile: UserProfile): AppliedProfileGoal {
        val target = requireNotNull(ProfileStageTarget.of(profile))
        return canonical(target.axis, target.goal, target.targetDistanceMeters, profile.userId)
    }

    private fun canonical(
        axis: Axis,
        goal: Goal?,
        distance: Double?,
        owner: Id,
    ): AppliedProfileGoal {
        require(axis != Axis.WEIGHT)
        val profile = UserProfile.initial(owner).copy(axis = axis, goal = goal, targetDistanceMeters = distance)
        return AppliedProfileGoal.from(axis, AssessmentPlanFactory.goalOf(profile), distance)
    }

    private class MissingInput(
        val reason: ReplacementFailure,
    ) : RuntimeException()

    private fun missing(reason: ReplacementFailure): Nothing = throw MissingInput(reason)
}
