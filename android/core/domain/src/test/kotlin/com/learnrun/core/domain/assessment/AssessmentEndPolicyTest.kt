package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.AssessmentLiveState
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndDecision
import com.learnrun.core.domain.assessment.model.Remaining
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T016: 종료 사유별 판정과 계속일 때의 HUD 값
class AssessmentEndPolicyTest {
    private val userId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000016"))

    private fun plan(
        experience: Experience = Experience.CURRENT,
        axis: Axis = Axis.DURATION,
        goal: Goal? = null,
        targetDistanceMeters: Double? = null,
    ): AssessmentPlan {
        val profile =
            UserProfile.initial(userId).copy(
                experience = experience,
                axis = axis,
                goal = goal,
                targetDistanceMeters = targetDistanceMeters,
            )
        return (AssessmentPlanFactory.create(profile, null) as DomainResult.Success).value
    }

    private fun live(
        elapsedMs: Long,
        movingMs: Long = elapsedMs,
        distanceMeters: Double = movingMs / 420.0,
        stoppedSinceMs: Long? = null,
        permissionRevoked: Boolean = false,
        resumedGapMs: Long? = null,
        userRequestedStop: Boolean = false,
    ) = AssessmentLiveState(
        elapsedMs = elapsedMs,
        movingMs = movingMs,
        distanceMeters = distanceMeters,
        currentPaceSecPerKm = 420.0,
        stoppedSinceMs = stoppedSinceMs,
        permissionRevoked = permissionRevoked,
        resumedGapMs = resumedGapMs,
        userRequestedStop = userRequestedStop,
    )

    private fun end(
        plan: AssessmentPlan,
        live: AssessmentLiveState,
    ) = AssessmentEndPolicy.evaluate(plan, live) as EndDecision.End

    @Test
    fun `더 이상 못 뛰겠어요를 누르면 그 시점에 USER로 끝낸다`() {
        val decision = end(plan(), live(480_000, userRequestedStop = true))

        assertEquals(EndDecision.End(MeasurementEndReason.USER, 480_000, null), decision)
    }

    @Test
    fun `20초 멈춤이면 멈춤이 시작된 시점에 STOP으로 끝낸다`() {
        val decision = end(plan(), live(740_000, movingMs = 720_000, stoppedSinceMs = 720_000))

        assertEquals(EndDecision.End(MeasurementEndReason.STOP, 720_000, AssessmentPhrases.STOPPED), decision)
    }

    @Test
    fun `20초 미만 멈춤은 계속 잰다`() {
        val decision = AssessmentEndPolicy.evaluate(plan(), live(739_999, movingMs = 720_000, stoppedSinceMs = 720_000))

        assertTrue(decision is EndDecision.Continue)
    }

    @Test
    fun `시간 목표는 쉬지 않고 버틴 시간이 닿으면 GOAL로 끝낸다`() {
        val plan = plan(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 1_200_000))

        // 경과 20분이어도 멈춘 시간이 빠져 버틴 시간이 모자라면 계속이다.
        assertTrue(AssessmentEndPolicy.evaluate(plan, live(1_200_000, movingMs = 1_190_000)) is EndDecision.Continue)
        assertEquals(
            EndDecision.End(MeasurementEndReason.GOAL, 1_210_000, AssessmentPhrases.GOAL_REACHED),
            end(plan, live(1_210_000, movingMs = 1_200_000)),
        )
    }

    @Test
    fun `거리 목표는 누적 거리가 닿으면 GOAL로 끝낸다`() {
        val plan = plan(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0))

        assertTrue(AssessmentEndPolicy.evaluate(plan, live(1_800_000, distanceMeters = 4_999.9)) is EndDecision.Continue)
        assertEquals(
            EndDecision.End(MeasurementEndReason.GOAL, 1_800_000, AssessmentPhrases.GOAL_REACHED),
            end(plan, live(1_800_000, distanceMeters = 5_000.0)),
        )
    }

    @Test
    fun `기록 줄이기는 목표 거리에 닿으면 GOAL이다`() {
        val plan = plan(axis = Axis.RECORD, targetDistanceMeters = 5_000.0)

        assertEquals(MeasurementEndReason.GOAL, end(plan, live(1_800_000, distanceMeters = 5_000.0)).endReason)
    }

    @Test
    fun `안전 상한은 경과 시간으로 본다`() {
        val plan = plan()

        assertTrue(AssessmentEndPolicy.evaluate(plan, live(5_399_999, movingMs = 5_000_000)) is EndDecision.Continue)
        assertEquals(
            EndDecision.End(MeasurementEndReason.SAFETY_LIMIT, 5_400_000, AssessmentPhrases.SAFETY_LIMIT),
            end(plan, live(5_400_000, movingMs = 5_000_000)),
        )
    }

    @Test
    fun `앱 종료 공백이 20초 이하면 이어서 재고 넘으면 공백 시작 시점에 APP_EXIT로 끝낸다`() {
        val plan = plan()

        assertTrue(AssessmentEndPolicy.evaluate(plan, live(615_000, movingMs = 600_000, resumedGapMs = 15_000)) is EndDecision.Continue)
        assertTrue(AssessmentEndPolicy.evaluate(plan, live(620_000, movingMs = 600_000, resumedGapMs = 20_000)) is EndDecision.Continue)
        assertEquals(
            EndDecision.End(MeasurementEndReason.APP_EXIT, 600_000, null),
            end(plan, live(640_000, movingMs = 600_000, resumedGapMs = 40_000)),
        )
    }

    @Test
    fun `위치 권한이 회수되면 그 시점에 PERMISSION_REVOKED로 끝낸다`() {
        assertEquals(
            EndDecision.End(MeasurementEndReason.PERMISSION_REVOKED, 300_000, null),
            end(plan(), live(300_000, permissionRevoked = true)),
        )
    }

    @Test
    fun `거리 목표를 이동 10분 전에 채우면 이동 10분까지 재고 남은 값은 10분까지 남은 시간이다`() {
        val plan = plan(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 1_000.0))

        val reached = AssessmentEndPolicy.evaluate(plan, live(360_000, distanceMeters = 1_000.0)) as EndDecision.Continue
        assertEquals(Remaining.MinimumMoving(240_000), reached.hud.remaining)
        // 20초 미만 멈춤으로 경과는 10분을 넘었어도 이동 시간이 모자라면 계속이다.
        assertTrue(AssessmentEndPolicy.evaluate(plan, live(615_000, movingMs = 599_999, distanceMeters = 1_500.0)) is EndDecision.Continue)
        assertEquals(
            EndDecision.End(MeasurementEndReason.GOAL, 615_000, AssessmentPhrases.GOAL_REACHED),
            end(plan, live(615_000, movingMs = 600_000, distanceMeters = 1_500.0)),
        )
    }

    @Test
    fun `시간 목표가 10분보다 짧아도 이동 10분에 GOAL로 끝낸다`() {
        val plan = plan(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 300_000))

        val reached = AssessmentEndPolicy.evaluate(plan, live(300_000)) as EndDecision.Continue
        assertEquals(Remaining.MinimumMoving(300_000), reached.hud.remaining)
        assertEquals(
            EndDecision.End(MeasurementEndReason.GOAL, 600_000, AssessmentPhrases.GOAL_REACHED),
            end(plan, live(600_000)),
        )
    }

    @Test
    fun `처음 달려요도 다른 경험과 같은 종료 판정과 90분 안전 상한이다`() {
        val goal = Goal(Axis.DISTANCE, distanceMeters = 1_000.0)
        val new = plan(experience = Experience.NEW, axis = Axis.DISTANCE, goal = goal)
        val current = plan(experience = Experience.CURRENT, axis = Axis.DISTANCE, goal = goal)

        listOf(live(360_000, distanceMeters = 1_000.0), live(600_000, distanceMeters = 1_600.0)).forEach { state ->
            assertEquals(AssessmentEndPolicy.evaluate(current, state), AssessmentEndPolicy.evaluate(new, state))
        }
        val noGoal = plan(experience = Experience.NEW)
        assertTrue(AssessmentEndPolicy.evaluate(noGoal, live(5_399_999)) is EndDecision.Continue)
        assertEquals(MeasurementEndReason.SAFETY_LIMIT, end(noGoal, live(5_400_000)).endReason)
    }

    @Test
    fun `계속이면 남은 목표나 안전 상한까지 남은 시간을 채운다`() {
        val duration = plan(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 1_200_000))
        val distance = plan(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val noGoal = plan(axis = Axis.DURATION)

        val d = AssessmentEndPolicy.evaluate(duration, live(500_000, movingMs = 480_000)) as EndDecision.Continue
        val m = AssessmentEndPolicy.evaluate(distance, live(500_000, distanceMeters = 1_200.0)) as EndDecision.Continue
        val n = AssessmentEndPolicy.evaluate(noGoal, live(500_000)) as EndDecision.Continue

        assertEquals(Remaining.GoalDuration(720_000), d.hud.remaining)
        assertEquals(Remaining.GoalDistance(3_800.0), m.hud.remaining)
        assertEquals(Remaining.SafetyLimit(4_900_000), n.hud.remaining)
        assertEquals(500_000, n.hud.movingMs)
        assertEquals(480_000, d.hud.movingMs)
        assertEquals(null, n.hud.stopEndsInMs)
        assertEquals(420.0, n.hud.currentPaceSecPerKm)
    }

    @Test
    fun `같은 tick에 여러 조건이면 권한 회수, 앱 종료, 사용자 종료, 멈춤, 목표, 안전 상한 순이다`() {
        val plan = plan(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 1_000.0))
        val all =
            live(
                elapsedMs = 5_400_000,
                movingMs = 1_000_000,
                distanceMeters = 2_000.0,
                stoppedSinceMs = 5_000_000,
                permissionRevoked = true,
                resumedGapMs = 30_000,
                userRequestedStop = true,
            )

        assertEquals(MeasurementEndReason.PERMISSION_REVOKED, end(plan, all).endReason)
        assertEquals(MeasurementEndReason.APP_EXIT, end(plan, all.copy(permissionRevoked = false)).endReason)
        assertEquals(MeasurementEndReason.USER, end(plan, all.copy(permissionRevoked = false, resumedGapMs = null)).endReason)
        assertEquals(
            MeasurementEndReason.STOP,
            end(plan, all.copy(permissionRevoked = false, resumedGapMs = null, userRequestedStop = false)).endReason,
        )
        assertEquals(
            MeasurementEndReason.GOAL,
            end(plan, all.copy(permissionRevoked = false, resumedGapMs = null, userRequestedStop = false, stoppedSinceMs = null)).endReason,
        )
    }
}
