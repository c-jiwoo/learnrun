package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * T071 → T131: 여정 전환을 주간 평가보다 먼저 하고 저장할 변경분만 반환한다.
 * 엔진은 아직 `newJourney`·직전 Journey 종료를 넘기지 않는다(T132). 여기서는 새 여정 사다리·상태·이력과 주간 값 보존만 본다.
 */
class StageReplacementPrepareTest {
    private val now = Instant.parse("2026-10-22T00:00:00Z")
    private val zone = ZoneId.of("Asia/Seoul")
    private val clock = FixedClock(now, zone)
    private val week = WeekCalendar.weekOf(now, zone)
    private val sample =
        SampleRunGenerator.generate(
            SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS,
            seed = 42,
            clock = FixedClock(now.minusSeconds(3_600), zone),
            owner = Id(UUID(0, 1)),
        )
    private val saved = sample.stageLadders.single()

    // 샘플 여정과 같은 고정값·최종 목표의 프로필. 이 값이면 여정을 바꾸지 않는다.
    private val profile =
        sample.profile.copy(
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = saved.fixedDurationMs, distanceMeters = saved.finalTargetDistanceMeters),
            targetDistanceMeters = null,
        )
    private val state = requireNotNull(sample.stageState)
    private val guide = sample.weeklyRunGuides.single()
    private val cursor = StageRuleCursor(state.userId, now.minusSeconds(60), week, zone)

    // 통과한 도전은 30분 동안 4.35km를 쉬지 않고 달렸다.
    private val runs =
        sample.runs.map {
            if (it.kind == RunKind.CHALLENGE) {
                it.copy(
                    tracking =
                        it.tracking.copy(
                            movingMs = 1_800_000,
                            maxContinuousMovingMs = 1_800_000,
                            distanceMeters = 4_350.0,
                            averagePaceSecPerKm = 1_800_000 / 4_350.0,
                        ),
                )
            } else {
                it
            }
        }
    private val context = ReplacementPreparationContext(profile, saved, emptyList(), runs, sample.measurements)
    private val engine: StageRuleEngine = StageRuleEngineImpl()

    @Test
    fun `샘플은 시간 고정 30분 여정에서 통과한 도전이 있는 상태다`() {
        assertTrue(saved.isJourney)
        assertEquals(1_800_000L, saved.fixedDurationMs)
        assertTrue(runs.any { it.kind == RunKind.CHALLENGE && it.judgement.status == JudgementStatus.PASSED })
        assertNoWrites(engine.prepare(state, sample.ladderReservations, clock, weekly(context)))
    }

    @Test
    fun `같은 주 cursor가 있어도 거리 고정 변경으로 새 여정 1단계를 만들고 guide와 기존 기록은 보존한다`() {
        val changed = profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val input = context.copy(profile = changed)
        val snapshots = runs.map { it.start to it.goalSnapshot }
        val result = engine.prepare(state, sample.ladderReservations, clock, weekly(input))
        val next = requireNotNull(result.newLadder)
        val after = requireNotNull(result.stageState)

        assertNull(result.replacementFailure)
        assertEquals(1, after.currentStageNumber)
        // 1단계 값 자체는 JourneyTransitionRuleTest가 본다. 샘플에는 5km 이상 쉬지 않고 달린 기록이 있어 0.9 없이 34분 44초다.
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 34L * 60_000 + 44_000), after.maintenanceGoal)
        assertEquals(next.firstStageGoal, after.maintenanceGoal)
        assertEquals(next.journeyId, after.journeyId)
        assertEquals(JourneyKind.REDUCE, after.journeyKind)
        assertEquals(2, next.journeyIndex)
        assertEquals(saved.id, next.previousLadderId)
        assertEquals(2, after.weeklyCompletedRuns)
        assertEquals(week, after.belongingWeek)
        assertEquals(LadderReplacementReason.GOAL_CHANGE, result.replacement?.reason)
        assertEquals(saved.journeyId, result.replacement?.previousJourneyId)
        assertNull(next.goalChangeReservationId)
        assertEquals(next.profileChangeId, result.replacement?.profileChangeId)
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)
        assertEquals(Axis.DURATION, guide.axis)
        assertEquals(3, guide.weeklyFrequency)
        assertEquals(2, guide.completedRuns)
        assertEquals(sample.ladderReservations, result.reservations)
        assertNull(result.effectiveProfile)
        assertTrue(result.appliedGoalChanges.isEmpty())
        assertEquals(snapshots, input.runs.map { it.start to it.goalSnapshot })

        val replay = engine.prepare(after, result.reservations, clock, weekly(input.copy(ladder = next)))
        assertEquals(after, replay.stageState)
        assertNoWrites(replay)
    }

    @Test
    fun `같은 축의 고정값이나 최종 목표가 바뀌어도 새 여정을 만든다`() {
        val final = (saved.finalTargetDistanceMeters ?: 5_000.0) + 1_000.0
        for (goal in listOf(
            Goal(Axis.DURATION, durationMs = 4_200_000),
            Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = final),
        )) {
            val input = context.copy(profile = profile.copy(goal = goal))
            val result = engine.prepare(state, sample.ladderReservations, clock, weekly(input))
            assertNull(result.replacementFailure)
            assertEquals(1, result.stageState?.currentStageNumber)
            assertEquals(goal.durationMs, result.newLadder?.fixedDurationMs)
            assertEquals(goal.distanceMeters, result.newLadder?.finalTargetDistanceMeters)
            assertEquals(JourneyKind.EXTEND, result.newLadder?.kind)
        }
    }

    @Test
    fun `만기 legacy 축과 목표를 먼저 적용해 새 guide의 축과 빈도를 정한다`() {
        val changes =
            listOf(
                change(401, GoalChangeValue.AxisValue(Axis.DURATION), GoalChangeValue.AxisValue(Axis.DISTANCE)),
                change(
                    402,
                    GoalChangeValue.GoalValue(requireNotNull(profile.goal)),
                    GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
                ),
                change(403, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4)),
            )
        val result =
            engine.prepare(
                state,
                sample.ladderReservations,
                clock,
                WeeklyPreparationContext(3, replacement = context.copy(goalChanges = changes)),
            )
        assertNull(result.replacementFailure)
        assertEquals(Axis.DISTANCE, result.effectiveProfile?.axis)
        assertEquals(4, result.effectiveProfile?.weeklyFrequency)
        assertEquals(Axis.DISTANCE, result.weeklyGuide?.axis)
        assertEquals(4, result.weeklyGuide?.weeklyFrequency)
        assertEquals(0, result.stageState?.weeklyCompletedRuns)
        assertEquals(changes.map { it.copy(status = GoalChangeStatus.APPLIED, appliedAt = now) }, result.appliedGoalChanges)
        assertEquals(changes[1].id, result.newLadder?.goalChangeReservationId)
        assertNull(result.newLadder?.profileChangeId)

        val appliedProfile = requireNotNull(result.effectiveProfile)
        val replay =
            engine.prepare(
                result.stageState,
                result.reservations,
                clock,
                WeeklyPreparationContext(
                    4,
                    result.weeklyGuide,
                    result.cursor,
                    context.copy(profile = appliedProfile, ladder = result.newLadder, goalChanges = result.appliedGoalChanges),
                ),
            )
        assertEquals(result.stageState, replay.stageState)
        assertNoWrites(replay)
    }

    @Test
    fun `미래 빈도 예약은 이번 주를 보존하고 다음 월요일 새 guide에만 적용한다`() {
        val change = change(404, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4), now)
        val input = context.copy(goalChanges = listOf(change))
        val before = engine.prepare(state, sample.ladderReservations, clock, weekly(input))
        assertNoWrites(before)
        assertEquals(state, before.stageState)

        val monday = Instant.parse("2026-10-25T15:00:00Z")
        val result =
            engine.prepare(
                state,
                sample.ladderReservations,
                FixedClock(monday, zone),
                WeeklyPreparationContext(3, cursor = cursor, replacement = input),
            )
        assertEquals(4, result.weeklyGuide?.weeklyFrequency)
        assertEquals(4, result.weeklyGuide?.slotKinds?.size)
        assertEquals(0, result.stageState?.weeklyCompletedRuns)
        assertEquals(state.currentStageNumber, result.stageState?.currentStageNumber)
        assertEquals(monday, result.appliedGoalChanges.single().appliedAt)
        assertNull(result.newLadder)
        assertNull(result.replacement)
    }

    @Test
    fun `남은 재측정 교체 예약은 출발해도 적용하지 않고 취소하며 목표 변경 여정만 만든다`() {
        val changed = profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val kept = reservation(changed, Goal(Axis.DISTANCE, distanceMeters = 2_500.0))
        val stale = reservation(profile, Goal(Axis.DURATION, durationMs = 1_050_000)).copy(id = Id(UUID(0, 501)))
        val port: LadderReplacementRule = DefaultLadderReplacementRule()
        // 003 공개 예약 검사는 그대로 남아 있지만 prepare는 판단과 관계없이 RESERVED를 닫는다.
        assertEquals(ReservationCheck.Keep, port.checkReservation(kept, Axis.DISTANCE, changed.goal, null))
        assertEquals(ReservationCheck.Cancel, port.checkReservation(stale, Axis.DISTANCE, changed.goal, null))
        val reservations = sample.ladderReservations + stale + kept
        for (start in listOf(false, true)) {
            val result = engine.prepare(state, reservations, clock, weekly(context.copy(profile = changed, applyReassessment = start)))
            assertNull(result.replacementFailure)
            assertEquals(LadderSource.GOAL_CHANGE, result.newLadder?.source)
            assertEquals(1, result.stageState?.currentStageNumber)
            assertEquals(LadderReservationStatus.CANCELLED, result.reservations.single { it.id == stale.id }.status)
            assertEquals(LadderReservationStatus.CANCELLED, result.reservations.single { it.id == kept.id }.status)
            assertEquals(sample.ladderReservations, result.reservations.dropLast(2))
            assertNull(result.pendingReplacement)
            assertFalse(result.reselectionRequired)
        }
        // 프로필이 그대로여도 남은 예약은 정리한다.
        val unchanged = engine.prepare(state, reservations, clock, weekly(context))
        assertNull(unchanged.newLadder)
        assertEquals(LadderReservationStatus.CANCELLED, unchanged.reservations.single { it.id == stale.id }.status)
    }

    @Test
    fun `체중 줄이기와 주간 빈도만 바꾼 프로필은 30분 여정을 유지한다`() {
        val weight = profile.copy(axis = Axis.WEIGHT, goal = Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8))
        assertNoWrites(engine.prepare(state, sample.ladderReservations, clock, weekly(context.copy(profile = weight))))
        val frequency =
            engine.prepare(
                state,
                sample.ladderReservations,
                clock,
                weekly(context.copy(profile = profile.copy(weeklyFrequency = 5))),
            )
        assertNull(frequency.newLadder)
        assertEquals(state, frequency.stageState)
    }

    @Test
    fun `필수 근거가 누락되면 만기 변경과 예약 취소와 주간 전환을 일부 저장하지 않는다`() {
        val changed = profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val pending = reservation(profile, Goal(Axis.DURATION, durationMs = 1_050_000))
        val due = change(405, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4))
        val result =
            engine.prepare(
                state,
                listOf(pending),
                clock,
                WeeklyPreparationContext(
                    3,
                    replacement =
                        context.copy(
                            profile = changed,
                            goalChanges = listOf(due),
                            runs = emptyList(),
                            measurements = emptyList(),
                        ),
                ),
            )
        assertEquals(ReplacementFailure.MISSING_APPLIED_MEASUREMENT, result.replacementFailure)
        assertEquals(state, result.stageState)
        assertEquals(listOf(pending), result.reservations)
        assertFalse(result.reselectionRequired)
        assertNoWrites(result)
    }

    @Test
    fun `첫 측정 전에는 만기 설정만 반환하고 임시 사다리와 guide를 만들지 않는다`() {
        val due = change(406, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4))
        val result =
            engine.prepare(
                null,
                emptyList(),
                clock,
                WeeklyPreparationContext(3, replacement = context.copy(ladder = null, goalChanges = listOf(due))),
            )
        assertNull(result.replacementFailure)
        assertEquals(4, result.effectiveProfile?.weeklyFrequency)
        assertEquals(GoalChangeStatus.APPLIED, result.appliedGoalChanges.single().status)
        assertNull(result.stageState)
        assertNull(result.newLadder)
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)
    }

    private fun weekly(input: ReplacementPreparationContext) = WeeklyPreparationContext(3, guide, cursor, input)

    private fun reservation(
        value: UserProfile,
        first: Goal,
    ): LadderReservation =
        sample.ladderReservations.single().copy(
            id = Id(UUID(0, 500)),
            axis = requireNotNull(value.axis),
            goal = value.goal,
            recommendedFirstGoal = first,
            choice = LadderChoice.DEFAULT,
            selectedFirstGoal = first,
            selectedAt = now.minusSeconds(30),
            boundary = ReservationBoundary.NEXT_STAGE_RUN,
            status = LadderReservationStatus.RESERVED,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
            appliedJourneyId = null,
            journeyKind = null,
        )

    private fun change(
        number: Long,
        previous: GoalChangeValue,
        next: GoalChangeValue,
        changedAt: Instant = Instant.parse("2026-10-14T00:00:00Z"),
    ) = GoalChangeReservation.create(Id(UUID(0, number)), state.userId, previous, next, changedAt, zone)

    private fun assertNoWrites(result: StartDecision) {
        assertNull(result.newLadder)
        assertNull(result.replacement)
        assertNull(result.effectiveProfile)
        assertTrue(result.appliedGoalChanges.isEmpty())
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)
    }
}
