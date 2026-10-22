package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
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

/** T071: 교체 평가를 주간 평가보다 먼저 하고 저장할 변경분만 반환한다. */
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
    private val profile = sample.profile.copy(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 3_600_000))
    private val saved = sample.stageLadders.single().copy(appliedProfileGoal = canonical(profile))
    private val state = requireNotNull(sample.stageState)
    private val guide = sample.weeklyRunGuides.single()
    private val cursor = StageRuleCursor(state.userId, now.minusSeconds(60), week, zone)
    private val runs =
        sample.runs.map {
            if (it.kind == RunKind.CHALLENGE) {
                it.copy(tracking = it.tracking.copy(movingMs = 1_320_000, distanceMeters = 3_100.0, averagePaceSecPerKm = 420.0))
            } else {
                it
            }
        }
    private val context = ReplacementPreparationContext(profile, saved, emptyList(), runs, sample.measurements, false)
    private val engine: StageRuleEngine = StageRuleEngineImpl()

    @Test
    fun `같은 주 cursor가 있어도 직접 축 변경을 반영하고 guide와 기존 기록은 보존한다`() {
        val changed = profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val input = context.copy(profile = changed)
        val snapshots = runs.map { it.start to it.goalSnapshot }
        val result = engine.prepare(state, sample.ladderReservations, clock, weekly(input))
        val next = requireNotNull(result.newLadder)
        val after = requireNotNull(result.stageState)

        assertNull(result.replacementFailure)
        assertEquals(7, after.currentStageNumber)
        assertEquals(3_100.0, after.maintenanceGoal.distanceMeters)
        assertEquals(2, after.weeklyCompletedRuns)
        assertEquals(week, after.belongingWeek)
        assertEquals(LadderReplacementReason.GOAL_CHANGE, result.replacement?.reason)
        assertEquals(canonical(changed), next.appliedProfileGoal)
        assertNull(next.goalChangeReservationId)
        assertEquals(next.profileChangeId, result.replacement?.profileChangeId)
        assertTrue(next.maxStageNumber - next.firstStageNumber + 1 in 1..30)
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
    fun `같은 축의 목표 변경과 목표 해제도 즉시 반영하고 미확인 스냅샷과 구분한다`() {
        for (goal in listOf(Goal(Axis.DURATION, durationMs = 4_200_000), null)) {
            val input = context.copy(profile = profile.copy(goal = goal))
            val result = engine.prepare(state, sample.ladderReservations, clock, weekly(input))
            assertEquals(7, result.stageState?.currentStageNumber)
            assertEquals(1_320_000L, result.newLadder?.firstStageGoal?.durationMs)
            assertEquals(canonical(input.profile), result.newLadder?.appliedProfileGoal)
            assertNull(result.replacementFailure)
        }
        val missing = context.copy(ladder = saved.copy(appliedProfileGoal = null))
        val result = engine.prepare(state, emptyList(), clock, weekly(missing))
        assertEquals(ReplacementFailure.MISSING_APPLIED_PROFILE_GOAL, result.replacementFailure)
        assertEquals(state, result.stageState)
        assertNull(result.newLadder)
        assertNull(result.replacement)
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
    fun `유효 재측정 선택은 목표 변경보다 우선하고 조회에서는 미리보기만 반환한다`() {
        val changed = profile.copy(axis = Axis.DISTANCE, goal = null)
        val pending = reservation(changed, Goal(Axis.DISTANCE, distanceMeters = 2_500.0))
        val stale = reservation(profile, Goal(Axis.DURATION, durationMs = 1_050_000)).copy(id = Id(UUID(0, 501)))
        val reservations = sample.ladderReservations + stale + pending
        val input = context.copy(profile = changed)
        val read = engine.prepare(state, reservations, clock, weekly(input))
        assertEquals(state, read.stageState)
        assertNull(read.newLadder)
        assertNull(read.replacement)
        assertEquals(pending.selectedFirstGoal, read.pendingReplacement?.firstGoal)
        assertEquals(7, read.pendingReplacement?.newLadderStartStage)
        assertEquals(LadderReservationStatus.CANCELLED, read.reservations.single { it.id == stale.id }.status)
        assertEquals(pending, read.reservations.last())
        assertTrue(read.reselectionRequired)

        val start = engine.prepare(state, reservations, clock, weekly(input.copy(applyReassessment = true)))
        assertNull(start.replacementFailure)
        assertEquals(LadderSource.REASSESSMENT, start.newLadder?.source)
        assertEquals(pending.selectedFirstGoal, start.newLadder?.firstStageGoal)
        assertEquals(7, start.stageState?.currentStageNumber)
        assertEquals(2, start.stageState?.weeklyCompletedRuns)
        assertEquals(LadderReservationStatus.APPLIED, start.reservations.last().status)
        assertNull(start.pendingReplacement)
        assertNull(start.weeklyGuide)

        val replay =
            engine.prepare(
                start.stageState,
                start.reservations,
                clock,
                weekly(input.copy(ladder = start.newLadder, applyReassessment = true)),
            )
        assertEquals(start.stageState, replay.stageState)
        assertNoWrites(replay)
    }

    @Test
    fun `003 공개 예약 검사와 prepare가 같은 취소 판단을 내린다`() {
        val changed = profile.copy(goal = Goal(Axis.DURATION, durationMs = 4_200_000))
        val pending = reservation(profile, Goal(Axis.DURATION, durationMs = 1_050_000))
        val port: LadderReplacementRule = DefaultLadderReplacementRule()
        assertEquals(ReservationCheck.Cancel, port.checkReservation(pending, Axis.DURATION, changed.goal, null))
        val result = engine.prepare(state, sample.ladderReservations + pending, clock, weekly(context.copy(profile = changed)))
        assertNull(result.replacementFailure)
        assertTrue(result.reselectionRequired)
        assertEquals(LadderReservationStatus.CANCELLED, result.reservations.last().status)
        assertEquals(LadderSource.GOAL_CHANGE, result.newLadder?.source)
        assertNull(result.pendingReplacement)
    }

    @Test
    fun `RECORD 미설정 목표는 거리 전용 목표와 같고 이전 예약 근거 복원도 취소나 교체하지 않는다`() {
        val raw = profile.copy(axis = Axis.RECORD, goal = null, targetDistanceMeters = 5_000.0)
        val firstGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 2_400_000)
        val origin =
            sample.ladderReservations.single().copy(
                axis = Axis.RECORD,
                goal = AssessmentPlanFactory.goalOf(raw),
                recommendedFirstGoal = firstGoal,
                selectedFirstGoal = firstGoal,
            )
        val ladder =
            saved.copy(
                axis = Axis.RECORD,
                targetDistanceMeters = 5_000.0,
                firstStageGoal = firstGoal,
                appliedProfileGoal = canonical(raw),
            )
        val step = requireNotNull(LadderCalculator().stepAt(ladder, state.currentStageNumber))
        val before =
            state.copy(
                axis = Axis.RECORD,
                firstStageGoal = firstGoal,
                maintenanceGoal = step.maintenanceGoal,
                challengeGoal = step.challengeGoal,
                targetPace = step.paceRange,
            )
        val pending = reservation(raw, firstGoal.copy(targetTimeMs = 1_800_000))
        val port: LadderReplacementRule = DefaultLadderReplacementRule()
        assertEquals(ReservationCheck.Keep, port.checkReservation(pending, Axis.RECORD, null, 5_000.0))
        for (snapshot in listOf(canonical(raw), null)) {
            for (goal in listOf(null, AssessmentPlanFactory.goalOf(raw))) {
                val input = context.copy(profile = raw.copy(goal = goal), ladder = ladder.copy(appliedProfileGoal = snapshot))
                for (selected in listOf(null, pending)) {
                    val reservations = listOfNotNull(origin, selected)
                    val result = engine.prepare(before, reservations, clock, weekly(input))
                    assertNull(result.replacementFailure)
                    assertEquals(before, result.stageState)
                    assertEquals(reservations, result.reservations)
                    assertEquals(selected?.selectedFirstGoal, result.pendingReplacement?.firstGoal)
                    assertFalse(result.reselectionRequired)
                    assertNoWrites(result)
                }
            }
        }
    }

    @Test
    fun `필수 근거가 누락되면 만기 변경과 예약 취소와 주간 전환을 일부 저장하지 않는다`() {
        val changed = profile.copy(axis = Axis.DISTANCE, goal = null)
        val pending = reservation(profile, Goal(Axis.DURATION, durationMs = 1_050_000))
        val due = change(405, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4))
        val result =
            engine.prepare(
                state,
                listOf(pending),
                clock,
                WeeklyPreparationContext(3, replacement = context.copy(profile = changed, goalChanges = listOf(due), runs = emptyList())),
            )
        assertEquals(ReplacementFailure.MISSING_BASIS_RUN, result.replacementFailure)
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

    private fun canonical(value: UserProfile) =
        AppliedProfileGoal.from(requireNotNull(value.axis), AssessmentPlanFactory.goalOf(value), value.targetDistanceMeters)

    private fun reservation(
        value: UserProfile,
        first: Goal,
    ): LadderReservation =
        sample.ladderReservations.single().copy(
            id = Id(UUID(0, 500)),
            axis = requireNotNull(value.axis),
            goal = AssessmentPlanFactory.goalOf(value),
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
