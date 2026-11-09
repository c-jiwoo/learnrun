package com.learnrun.feature.stage.home

import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.ChallengeAvailability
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
}
