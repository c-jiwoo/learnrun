package com.learnrun.feature.stage.home

import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.JourneySummary
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

/** 홈에서 잠긴 스테이지를 골라 기록 도전을 준비하는 규칙(004 FR-019·FR-020). */
class HomeModelTest {
    private val ladderId = Id(UUID.fromString("00000000-0000-0000-0000-000000000099"))
    private val pace = PaceRange(fastSecPerKm = 455.0, slowSecPerKm = 485.0)

    @Test
    fun `바로 위 단계와 그 위 잠긴 단계 모두 기록 도전을 고를 수 있다`() {
        val plan = plan()

        assertTrue(plan.canChallenge(6))
        assertTrue(plan.canChallenge(8))
        assertTrue(plan.canChallenge(30))
        assertFalse(plan.canChallenge(5))
        assertFalse(plan.canChallenge(4))
        assertFalse(plan.canChallenge(31))
    }

    @Test
    fun `추천 핀은 바로 위 단계에만 남고 더 위 단계는 잠김으로 그린다`() {
        val plan = plan()

        assertEquals(StageNodeState.NEXT, plan.nodeState(6))
        assertEquals(StageNodeState.LOCKED, plan.nodeState(8))
    }

    @Test
    fun `잠긴 단계 목표와 페이스는 계획의 실제 도전 대상 값을 쓴다`() {
        // 사다리 규칙으로 셈하면 26분이 나오지만, 계획은 실제 저장 사다리 값 27분과 다른 페이스를 준다.
        val plan = plan()

        assertEquals(minutes(27), plan.goalFor(8))
        assertEquals(PaceRange(430.0, 460.0), plan.paceFor(8))
        assertEquals(minutes(22), plan.goalFor(6))
    }

    @Test
    fun `최고 단계면 위로 고를 도전이 없다`() {
        val plan = plan().copy(challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false), challengeTargets = emptyMap())

        assertFalse(plan.canChallenge(6))
    }

    @Test
    fun `다음 단계와의 차이는 고정 폭이 아니라 실제 다음 단계 목표와의 차이다`() {
        // 지금 20분, 바로 위 22분이면 고정 폭과 상관없이 2분 늘어난다.
        assertEquals(StageStep(minutes(2), shrinks = false), plan().nextStageStep())
    }

    @Test
    fun `줄이기 여정은 목표 기록이 줄어든 시간을 차이로 낸다`() {
        val from = Goal(axis = Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_800_000)
        val to = Goal(axis = Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_783_000)

        assertEquals(StageStep(Goal(axis = Axis.DURATION, durationMs = 17_000), shrinks = true), stepBetween(from, to))
    }

    @Test
    fun `늘리기 여정은 같은 시간 안에 늘어난 거리를 차이로 낸다`() {
        val from = Goal(axis = Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_970.0)
        val to = Goal(axis = Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_030.0)

        assertEquals(StageStep(Goal(axis = Axis.DISTANCE, distanceMeters = 60.0), shrinks = false), stepBetween(from, to))
    }

    @Test
    fun `여정 마지막 단계면 다음 단계와의 차이가 없다`() {
        val plan = plan().copy(challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false), challengeTargets = emptyMap())

        assertNull(plan.nextStageStep())
    }

    @Test
    fun `계획에 없는 위 단계는 고정 폭으로 셈하지 않고 가장 높은 실제 단계 목표를 쓴다`() {
        val plan = plan().copy(challengeTargets = plan().challengeTargets.filterKeys { it <= 10 })

        assertEquals(plan.goalFor(10), plan.goalFor(15))
        assertEquals(minutes(30), plan.goalFor(30))
    }

    // FR-004(2026-11-17): 홈 아래 내 목표 카드 값.
    @Test
    fun `늘리기 여정은 지금 단계 거리와 목표 거리 차이와 남은 단계를 낸다`() {
        val progress =
            journeyPlan(
                JourneyKind.EXTEND,
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 3_200.0),
            ).journeyGoalProgress()!!

        assertEquals(GoalMetric.DISTANCE, progress.metric)
        assertEquals(3_200.0, progress.now)
        assertEquals(1_800.0, progress.remaining!!, 0.001)
        assertEquals(12, progress.remainingStages)
        assertEquals(5f / 17, progress.fraction, 0.0001f)
    }

    @Test
    fun `줄이기 여정은 지금 기록에서 목표 기록까지 줄일 시간을 낸다`() {
        val fixed = Goal(axis = Axis.DISTANCE, distanceMeters = 10_000.0)
        val progress =
            journeyPlan(
                JourneyKind.REDUCE,
                journeyGoal = fixed.copy(targetTimeMs = Duration.ofMinutes(60).toMillis()),
                currentGoal = fixed.copy(targetTimeMs = Duration.ofMinutes(66).toMillis()),
            ).journeyGoalProgress()!!

        assertEquals(GoalMetric.RECORD, progress.metric)
        assertEquals(Duration.ofMinutes(6).toMillis().toDouble(), progress.remaining)
    }

    @Test
    fun `시간 버티기 여정은 이어 달릴 시간 차이를 낸다`() {
        val progress =
            journeyPlan(
                JourneyKind.HOLD,
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(12).toMillis()),
            ).journeyGoalProgress()!!

        assertEquals(GoalMetric.DURATION, progress.metric)
        assertEquals(Duration.ofMinutes(18).toMillis().toDouble(), progress.remaining)
    }

    @Test
    fun `거리 버티기 여정은 이어 달릴 거리 차이를 낸다`() {
        val progress =
            journeyPlan(
                JourneyKind.HOLD,
                journeyGoal = Goal(axis = Axis.DISTANCE, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DISTANCE, distanceMeters = 2_000.0),
            ).journeyGoalProgress()!!

        assertEquals(GoalMetric.DISTANCE, progress.metric)
        assertEquals(3_000.0, progress.remaining)
    }

    @Test
    fun `줄이기 여정에 지금 기록이 없으면 비교 값을 두지 않는다`() {
        val fixed = Goal(axis = Axis.DISTANCE, distanceMeters = 10_000.0)
        val progress =
            journeyPlan(
                JourneyKind.REDUCE,
                journeyGoal = fixed.copy(targetTimeMs = Duration.ofMinutes(60).toMillis()),
                currentGoal = fixed,
            ).journeyGoalProgress()!!

        assertNull(progress.metric)
        assertNull(progress.remaining)
        assertEquals(12, progress.remainingStages)
    }

    @Test
    fun `비교할 값이 없으면 남은 단계만 남기고 목표를 넘은 값은 0으로 둔다`() {
        val missing =
            journeyPlan(
                JourneyKind.EXTEND,
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES),
            ).journeyGoalProgress()!!
        assertNull(missing.metric)
        assertNull(missing.now)
        assertNull(missing.remaining)

        val over =
            journeyPlan(
                JourneyKind.EXTEND,
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_100.0),
            ).journeyGoalProgress()!!
        assertEquals(0.0, over.remaining)
    }

    @Test
    fun `여정이 없거나 다음 목표를 기다리면 내 목표 카드를 두지 않는다`() {
        assertNull(plan().journeyGoalProgress())
        val waiting =
            journeyPlan(
                JourneyKind.EXTEND,
                journeyGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
                currentGoal = Goal(axis = Axis.DURATION, durationMs = THIRTY_MINUTES, distanceMeters = 5_000.0),
            ).copy(challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false))
        assertNull(waiting.journeyGoalProgress())
    }

    private fun journeyPlan(
        kind: JourneyKind,
        journeyGoal: Goal,
        currentGoal: Goal,
    ): TodayRunPlan {
        val plan = plan()
        return plan.copy(
            journey =
                JourneySummary(
                    journeyId = Id(UUID(0, 9)),
                    journeyIndex = 1,
                    kind = kind,
                    fixedGoal = journeyGoal,
                    journeyGoal = journeyGoal,
                    intermediateGoal = false,
                    stageCount = 17,
                ),
            maintenance = requireNotNull(plan.maintenance).copy(goal = currentGoal),
        )
    }

    private fun plan(): TodayRunPlan {
        val maintenance = target(5, RunSlotKind.MAINTENANCE, minutes(20), pace)
        return TodayRunPlan(
            version = 1L,
            readiness = StageReadiness.READY,
            axis = Axis.DURATION,
            currentStageNumber = 5,
            ladderId = ladderId,
            weeklyFrequency = 3,
            completedRuns = 0,
            nextSlotIndex = 1,
            defaultKind = RunSlotKind.MAINTENANCE,
            defaultSelection = RunSelection(RunSlotKind.MAINTENANCE),
            selectableStages = 1..5,
            maintenance = maintenance,
            challenge = ChallengeAvailability.Available(6, minutes(22), pace),
            challengeTargets =
                (6..30).associateWith { stage ->
                    when (stage) {
                        8 -> target(8, RunSlotKind.CHALLENGE, minutes(27), PaceRange(430.0, 460.0))
                        else -> target(stage, RunSlotKind.CHALLENGE, minutes(20 + (stage - 5) * 2), pace)
                    }
                },
        )
    }

    private fun target(
        stage: Int,
        kind: RunSlotKind,
        goal: Goal,
        paceRange: PaceRange,
    ) = ResolvedRunTarget(
        kind = kind,
        axis = Axis.DURATION,
        targetDistanceMeters = null,
        ladderId = ladderId,
        currentStageNumber = 5,
        selectedStageNumber = 5,
        challengeStageNumber = stage.takeIf { kind == RunSlotKind.CHALLENGE },
        challengeGoal = goal.takeIf { kind == RunSlotKind.CHALLENGE },
        goal = goal,
        paceRange = paceRange,
    )

    private fun minutes(value: Int) = Goal(axis = Axis.DURATION, durationMs = Duration.ofMinutes(value.toLong()).toMillis())

    private companion object {
        val THIRTY_MINUTES = Duration.ofMinutes(30).toMillis()
    }
}
