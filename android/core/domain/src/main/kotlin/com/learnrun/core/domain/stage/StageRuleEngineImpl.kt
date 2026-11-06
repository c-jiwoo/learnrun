package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementDecision
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide

class StageRuleEngineImpl(
    // 첫 사다리가 여정 규칙으로 바뀌어 더 쓰지 않는다. 기존 생성자 호출 호환용으로 LadderRules와 함께 T146에서 지운다.
    @Suppress("UNUSED_PARAMETER") rules: LadderRules = DefaultLadderRules(),
    private val calculator: LadderCalculator = LadderCalculator(),
    private val planner: WeeklyPlanner = WeeklyPlanner(),
    private val journeyRules: JourneyRules = DefaultJourneyRules(calculator = calculator),
    private val transitionRule: JourneyTransitionRule = JourneyTransitionRule(calculator, journeyRules),
) : StageRuleEngine {
    // 주간·교체 입력이 없는 기존 호출은 저장값을 추측하지 않는다.
    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
    ): StartDecision = StartDecision(state, reservations, replacement = null)

    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        weekly: WeeklyPreparationContext,
    ): StartDecision {
        val now = clock.now()
        val zone = clock.zoneId()
        val evaluationClock =
            object : Clock {
                override fun now() = now

                override fun zoneId() = zone
            }
        val replacementContext = weekly.replacement
        val replacement = replacementContext?.let { transitionRule.prepare(state, reservations, evaluationClock, it) }
        if (replacement?.failure != null) {
            return StartDecision(state, reservations, replacement = null, replacementFailure = replacement.failure)
        }
        // stage-1.x 사다리만 있는 계정은 목표 변경 대신 마지막 적용 측정으로 첫 여정을 만든다(FR-043, research §15).
        val legacy =
            when (val reset = replacementContext?.let { legacyReset(state, it, checkNotNull(replacement), evaluationClock) }) {
                null -> null
                is LegacyReset.Failed -> return StartDecision(state, reservations, replacement = null, replacementFailure = reset.reason)
                is LegacyReset.Created -> reset
            }
        val decision =
            StartDecision(
                stageState = legacy?.state ?: replacement?.stageState ?: state,
                reservations = replacement?.reservations ?: reservations,
                replacement = replacement?.replacement,
                newLadder = legacy?.ladder ?: replacement?.ladder,
                newJourney = legacy?.journey ?: replacement?.journey,
                endedJourney = replacement?.endedJourney,
                effectiveProfile = replacement?.effectiveProfile?.takeIf { it != replacementContext?.profile },
                appliedGoalChanges = replacement?.goalChanges.orEmpty().filter { it !in replacementContext?.goalChanges.orEmpty() },
            )
        val effectiveState = decision.stageState ?: return decision
        val frequency = replacement?.effectiveProfile?.weeklyFrequency ?: weekly.weeklyFrequency
        val week = WeekCalendar.weekOf(now, zone)
        val savedGuide = weekly.guide
        require(savedGuide == null || (savedGuide.userId == effectiveState.userId && savedGuide.weekStart == week)) {
            "Weekly guide must belong to the evaluated user and week"
        }
        val savedCursor = weekly.cursor
        require(savedCursor == null || savedCursor.userId == effectiveState.userId) {
            "Weekly cursor must belong to the evaluated user"
        }
        val guide =
            savedGuide ?: WeeklyRunGuide(
                userId = effectiveState.userId,
                weekStart = week,
                zoneId = zone,
                weeklyFrequency = frequency,
                axis = effectiveState.axis,
                slotKinds = planner.slotKinds(frequency),
                recognizedRunIds = emptySet(),
                lowerStageSuggestedAt = null,
                createdAt = now,
                revision = 0,
                updatedAt = now,
            )
        val preparedState =
            if (effectiveState.belongingWeek == week && effectiveState.weeklyCompletedRuns == guide.completedRuns) {
                effectiveState
            } else {
                effectiveState.copy(belongingWeek = week, weeklyCompletedRuns = guide.completedRuns)
            }
        val cursor =
            if (savedGuide == null || savedCursor == null || savedCursor.lastEvaluatedWeek != week || savedCursor.zoneId != zone) {
                StageRuleCursor(effectiveState.userId, now, week, zone)
            } else {
                null
            }
        return decision.copy(
            stageState = preparedState,
            weeklyGuide = if (savedGuide == null) guide else null,
            cursor = cursor,
        )
    }

    // 기존 호출에는 불변 사다리·소속 주·시각이 없으므로 PENDING을 임의로 확정하지 않는다.
    override fun applyJudgement(
        state: StageState,
        run: RunRecord,
    ): StageDecision = StageDecision(judgement = run.judgement, stageState = null)

    override fun applyJudgement(
        state: StageState,
        run: RunRecord,
        context: JudgementContext,
    ): StageDecision = JudgementRule(calculator = calculator).apply(state, run, context)

    /**
     * 첫 측정 "시작" 확정(FR-005·008·036). 003이 예약에 남긴 [JourneyRules.firstJourney] 결과(1단계 목표·페이스·여정 종류)로
     * 같은 규칙의 여정을 다시 풀어 첫 여정(`journeyIndex = 1`)과 001 [Journey]를 만든다.
     * `choice`는 기본값만 받는다. 체감 강도·추천 비율은 계산에 쓰지 않는다.
     */
    override fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        clock: Clock,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
    ): InitialLadder {
        if (reservation.boundary != ReservationBoundary.INITIAL_SELECTION) invalid(ValidationCodes.NOT_ALLOWED, "boundary")
        if (choice != LadderChoice.DEFAULT) invalid(ValidationCodes.NOT_ALLOWED, "choice")
        // 새 여정은 시간 고정·거리 고정만 쓴다. 이전 RECORD 예약은 003이 거리 고정으로 바꿔 다시 만든다.
        if (reservation.axis != Axis.DURATION && reservation.axis != Axis.DISTANCE) invalid(ValidationCodes.NOT_ALLOWED, "axis")
        val slots = planner.slotKinds(weeklyFrequency)
        val now = clock.now()
        val zone = clock.zoneId()
        val applicationClock =
            object : Clock {
                override fun now() = now

                override fun zoneId() = zone
            }
        val first = reservation.recommendedFirstGoal
        val solved =
            journeyRules.fromFirstStage(
                kind = reservation.journeyKind ?: kindOf(first),
                firstStageGoal = first,
                firstPaceRange = reservation.recommendedPace,
                target = ProfileStageTarget.of(reservation.axis, reservation.goal, null),
            )
        // 처음 달려요의 가장 긴 연속 구간은 버티기 1단계에만 쓰인다(research §12). 1단계 자체는 예약에 남은 값이다.
        if (longestContinuous != null && solved.kind != JourneyKind.HOLD) invalid(ValidationCodes.MISMATCH, "longestContinuous")
        // 003 측정 결과 화면에서 고른 중간 목표를 범위 안인지 다시 검사한다(FR-010).
        val preview = journeyRules.selectJourneyGoal(solved, journeyGoal)
        val ladder =
            calculator.createJourney(
                plan = preview.plan,
                source = LadderSource.FIRST_ASSESSMENT,
                previous = null,
                finalTarget = preview.finalTarget,
                intermediateGoal = preview.intermediateGoal,
                basis =
                    LadderBasis(
                        userId = reservation.userId,
                        ladderReservationId = reservation.id,
                        basisMeasurementId = reservation.measurementId,
                    ),
                clock = applicationClock,
                // 서버 profileMatches와 같이 여정 축·고정값·최종 목표를 남긴다(목표 변경 판단과 같은 값).
                appliedProfileGoal = AppliedProfileGoal.forJourney(ProfileStageTarget.of(reservation.axis, reservation.goal, null)),
            )
        val step = checkNotNull(calculator.stepAt(ladder, 1))
        val journey =
            Journey(
                id = requireNotNull(ladder.journeyId),
                userId = reservation.userId,
                kind = preview.kind,
                axis = ladder.axis,
                fixedGoal = preview.fixedGoal,
                // 001 Journey는 버티기 finalGoal을 고정값으로 둔다. 중간 목표는 사다리 journeyGoal에만 있다.
                finalGoal = if (preview.kind == JourneyKind.HOLD) preview.fixedGoal else preview.journeyGoal,
                ladderId = ladder.id,
                stageCount = ladder.maxStageNumber,
                startBasis = JourneyStartBasis.MEASUREMENT,
                startBasisId = reservation.measurementId,
                startedAt = now,
                endedAt = null,
                endReason = null,
            )
        val guide =
            WeeklyRunGuide(
                userId = reservation.userId,
                weekStart = WeekCalendar.weekOf(now, zone),
                zoneId = zone,
                weeklyFrequency = weeklyFrequency,
                axis = reservation.axis,
                slotKinds = slots,
                recognizedRunIds = emptySet(),
                lowerStageSuggestedAt = null,
                createdAt = now,
                revision = 0,
                updatedAt = now,
            )
        return InitialLadder(
            ladderId = ladder.id,
            firstStageNumber = step.stageNumber,
            firstStageGoal = step.maintenanceGoal,
            challengeGoal = step.challengeGoal,
            targetPace = step.paceRange,
            ladder = ladder,
            firstGuide = guide,
            journey = journey,
        )
    }

    private sealed interface LegacyReset {
        data class Created(
            val ladder: StageLadder,
            val journey: Journey,
            val state: StageState,
        ) : LegacyReset

        data class Failed(
            val reason: ReplacementFailure,
        ) : LegacyReset
    }

    /**
     * 기존 계정 처리(FR-043, research §15). 지금 상태가 `stage-1.x` 사다리를 가리키면 마지막 적용 측정(`StageState.assessmentId`)과
     * 지금 프로필로 첫 여정과 같은 규칙의 `LEGACY_RESET` 여정(`journeyIndex = 1`)을 만들고 StageState를 그 1단계로 바꾼다.
     * "시작" 확인을 받지 않고, 첫 여정이라 교체 이력은 남기지 않는다(001 data-model §4-1). 측정 포인터는 그대로 둔다.
     * 적용 측정이 없거나 그 측정으로 1단계를 풀 수 없으면 [ReplacementFailure.NEEDS_FIRST_ASSESSMENT]다.
     * 처음 달려요 측정은 측정 run에 저장된 최대 연속 이동 시간·거리를 가장 긴 연속 구간으로 쓴다.
     */
    private fun legacyReset(
        state: StageState?,
        context: ReplacementPreparationContext,
        transition: ReplacementDecision,
        clock: Clock,
    ): LegacyReset? {
        if (state == null) return null
        val saved = context.ladder ?: return null
        if (saved.isJourney || saved.id != state.ladderId || saved.userId != state.userId) return null
        val now = clock.now()
        val needsAssessment = LegacyReset.Failed(ReplacementFailure.NEEDS_FIRST_ASSESSMENT)
        val measurement =
            context.measurements.firstOrNull {
                it.id == state.assessmentId && it.userId == state.userId && it.valid && it.validate() is DomainResult.Success &&
                    !it.measuredAt.isAfter(now)
            } ?: return needsAssessment
        val target =
            ProfileStageTarget.of(transition.effectiveProfile)
                ?: return LegacyReset.Failed(ReplacementFailure.INVALID_INPUT)
        val profileGoal = AppliedProfileGoal.forJourney(target)
        val longest =
            if (measurement.configuration == AssessmentConfiguration.WALK_RUN) {
                context.runs
                    .firstOrNull { it.id == measurement.runId && it.userId == state.userId }
                    ?.tracking
                    ?.let { tracking ->
                        val durationMs = tracking.maxContinuousMovingMs
                        val distance = tracking.maxContinuousDistanceMeters
                        if (durationMs != null && distance != null && durationMs > 0L && distance > 0.0) {
                            ContinuousSegment(durationMs, distance)
                        } else {
                            null
                        }
                    } ?: return needsAssessment
            } else {
                null
            }
        val preview =
            try {
                journeyRules.firstJourney(measurement, ProfileStageTarget(profileGoal.axis, profileGoal.goal, null), longest)
            } catch (_: JourneyValidationException) {
                return needsAssessment
            }
        val ladder =
            calculator.createJourney(
                plan = preview.plan,
                source = LadderSource.LEGACY_RESET,
                previous = null,
                finalTarget = preview.finalTarget,
                intermediateGoal = preview.intermediateGoal,
                basis = LadderBasis(userId = state.userId, basisMeasurementId = measurement.id),
                clock = clock,
                appliedProfileGoal = profileGoal,
            )
        val step = checkNotNull(calculator.stepAt(ladder, 1))
        val journey =
            Journey(
                id = requireNotNull(ladder.journeyId),
                userId = state.userId,
                kind = preview.kind,
                axis = ladder.axis,
                fixedGoal = preview.fixedGoal,
                // 001 Journey는 버티기 finalGoal을 고정값으로 둔다. 중간 목표는 사다리 journeyGoal에만 있다.
                finalGoal = if (preview.kind == JourneyKind.HOLD) preview.fixedGoal else preview.journeyGoal,
                ladderId = ladder.id,
                stageCount = ladder.maxStageNumber,
                // 001 서버: 1.6.0 전 상태는 그 assessmentId를 근거로 한 MEASUREMENT 여정으로만 첫 여정을 시작한다.
                startBasis = JourneyStartBasis.MEASUREMENT,
                startBasisId = measurement.id,
                startedAt = now,
                endedAt = null,
                endReason = null,
            )
        if (journey.validate() !is DomainResult.Success) return LegacyReset.Failed(ReplacementFailure.INVALID_INPUT)
        val base = transition.stageState ?: state
        return LegacyReset.Created(
            ladder = ladder,
            journey = journey,
            state =
                base.copy(
                    currentStageNumber = 1,
                    reachedAt = now,
                    axis = ladder.axis,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = 1,
                    firstStageGoal = ladder.firstStageGoal,
                    journeyId = journey.id,
                    journeyKind = journey.kind,
                ),
        )
    }

    /** 여정 종류가 없는 이전 예약은 1단계 모양으로 읽는다. 목표 거리·기록이 없으면 버티기다. */
    private fun kindOf(first: Goal): JourneyKind =
        when {
            first.axis == Axis.DURATION && first.distanceMeters != null -> JourneyKind.EXTEND
            first.axis == Axis.DISTANCE && first.targetTimeMs != null -> JourneyKind.REDUCE
            else -> JourneyKind.HOLD
        }

    private fun invalid(
        code: String,
        field: String,
    ): Nothing = throw JourneyValidationException(code, field)
}
