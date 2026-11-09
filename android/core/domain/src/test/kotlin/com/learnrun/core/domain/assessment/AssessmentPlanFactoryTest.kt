package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.assessment.model.Segment
import com.learnrun.core.domain.assessment.model.SegmentKind
import com.learnrun.core.domain.assessment.model.VoiceCue
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// T015: 측정 구성·종료 목표·goalSnapshot.goal(research R3)·segment·음성 일정·측정 구분·워치 단독 거절
class AssessmentPlanFactoryTest {
    private val userId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000015"))

    private fun profile(
        experience: Experience = Experience.CURRENT,
        axis: Axis = Axis.DURATION,
        goal: Goal? = null,
        targetDistanceMeters: Double? = null,
    ) = UserProfile.initial(userId).copy(
        experience = experience,
        axis = axis,
        goal = goal,
        targetDistanceMeters = targetDistanceMeters,
        weeklyFrequency = 3,
    )

    private fun plan(
        profile: UserProfile,
        stage: StageState? = null,
    ) = (AssessmentPlanFactory.create(profile, stage) as DomainResult.Success).value

    @Test
    fun `처음 달려요는 걷기 달리기 섞기와 30분 안전 상한이다`() {
        val plan = plan(profile(experience = Experience.NEW))

        assertEquals(AssessmentConfiguration.WALK_RUN, plan.configuration)
        assertEquals(30L * 60_000, plan.safetyLimitMs)
    }

    @Test
    fun `예전에 달렸어요와 지금도 달려요는 편한 페이스와 90분 안전 상한이다`() {
        listOf(Experience.PAST, Experience.CURRENT).forEach { experience ->
            val plan = plan(profile(experience = experience))

            assertEquals(AssessmentConfiguration.COMFORTABLE, plan.configuration)
            assertEquals(90L * 60_000, plan.safetyLimitMs)
            assertEquals(listOf(Segment(SegmentKind.RUN, 0, 90L * 60_000)), plan.segments)
        }
    }

    @Test
    fun `시간 축은 목표 시간이 있으면 종료 목표로 쓰고 없으면 goal이 null이다`() {
        val withGoal = plan(profile(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 1_800_000)))
        val without = plan(profile(axis = Axis.DURATION, goal = null))

        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), withGoal.goal)
        assertEquals(EndTarget.Duration(1_800_000), withGoal.endTarget)
        assertNull(without.goal)
        assertNull(without.endTarget)
    }

    @Test
    fun `거리 축은 목표 거리가 있으면 종료 목표로 쓴다`() {
        val plan = plan(profile(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)))

        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0), plan.goal)
        assertEquals(EndTarget.Distance(5_000.0), plan.endTarget)
    }

    @Test
    fun `기록 줄이기는 목표 거리로 끝내고 목표 기록이 없으면 distanceMeters만 남긴다`() {
        val noTime = plan(profile(axis = Axis.RECORD, goal = null, targetDistanceMeters = 5_000.0))
        val withTime =
            plan(
                profile(
                    axis = Axis.RECORD,
                    goal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000),
                    targetDistanceMeters = 5_000.0,
                ),
            )

        assertEquals(Goal(Axis.RECORD, distanceMeters = 5_000.0), noTime.goal)
        assertEquals(EndTarget.Distance(5_000.0), noTime.endTarget)
        assertEquals(5_000.0, noTime.targetDistanceMeters)
        assertEquals(Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000), withTime.goal)
    }

    @Test
    fun `체중 줄이기는 목표 없는 이어 달리는 시간 측정으로 계획한다`() {
        val weightGoal = Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8)
        val withGoal = plan(profile(axis = Axis.WEIGHT, goal = weightGoal, targetDistanceMeters = 5_000.0))
        val without = plan(profile(axis = Axis.WEIGHT, goal = null))

        listOf(withGoal, without).forEach { plan ->
            assertEquals(Axis.DURATION, plan.axis)
            assertNull(plan.goal)
            assertNull(plan.endTarget)
            assertNull(plan.targetDistanceMeters)
            assertEquals(90L * 60_000, plan.safetyLimitMs)
        }
        assertNull(AssessmentPlanFactory.goalOf(profile(axis = Axis.WEIGHT, goal = weightGoal)))
    }

    // T087: 측정 종료 목표는 프로필 값만 쓴다. 스테이지 고정값의 기본값(30분·5km)은 측정에 들어오지 않는다(FR-002, research R3).
    // 002 T170 전에는 ProfileStageTarget도 프로필 값을 그대로 넘겨서, 측정이 ProfileStageTarget을 다시 써도 이 테스트는 통과한다.
    // T170이 빈 목표를 30분·5km로 채우고 기록 줄이기를 거리 고정으로 바꾸면 그때부터 이 테스트가 그런 회귀를 잡는다.
    @Test
    fun `측정 종료 목표는 스테이지 기본 고정값을 쓰지 않고 프로필 목표만 쓴다`() {
        listOf(Axis.DURATION, Axis.DISTANCE).forEach { axis ->
            val plan = plan(profile(axis = axis, goal = null))

            assertEquals(axis, plan.axis)
            assertNull(plan.goal)
            assertNull(plan.endTarget)
            assertEquals(90L * 60_000, plan.safetyLimitMs)
            assertNull(AssessmentPlanFactory.goalOf(profile(axis = axis, goal = null)))
        }

        val record = plan(profile(axis = Axis.RECORD, goal = null, targetDistanceMeters = 10_000.0))

        assertEquals(Axis.RECORD, record.axis)
        assertEquals(Goal(Axis.RECORD, distanceMeters = 10_000.0), record.goal)
        assertEquals(EndTarget.Distance(10_000.0), record.endTarget)
        assertEquals(10_000.0, record.targetDistanceMeters)
    }

    @Test
    fun `걷기 달리기 섞기는 달리기 1분부터 걷기 1분과 번갈아 안전 상한까지 이어진다`() {
        val plan = plan(profile(experience = Experience.NEW))

        assertEquals(30, plan.segments.size)
        assertEquals(Segment(SegmentKind.RUN, 0, 60_000), plan.segments[0])
        assertEquals(Segment(SegmentKind.WALK, 60_000, 120_000), plan.segments[1])
        assertEquals(Segment(SegmentKind.WALK, 29L * 60_000, 30L * 60_000), plan.segments.last())
        plan.segments.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test
    fun `음성은 출발 직후 시작 안내 한 번과 구간이 바뀔 때마다 나온다`() {
        val walkRun = plan(profile(experience = Experience.NEW))
        val comfortable = plan(profile(experience = Experience.PAST))

        assertEquals(VoiceCue(0, AssessmentPhrases.START), walkRun.voiceCues.first())
        assertEquals(VoiceCue(60_000, AssessmentPhrases.SEGMENT_WALK), walkRun.voiceCues[1])
        assertEquals(VoiceCue(120_000, AssessmentPhrases.SEGMENT_RUN), walkRun.voiceCues[2])
        assertEquals(30, walkRun.voiceCues.size)
        assertEquals(listOf(VoiceCue(0, AssessmentPhrases.START)), comfortable.voiceCues)
    }

    @Test
    fun `stage가 없으면 첫 측정, 있으면 재측정이다`() {
        assertEquals(MeasurementType.FIRST, plan(profile()).type)
        assertEquals(MeasurementType.REASSESSMENT, plan(profile(), stage()).type)
    }

    @Test
    fun `축이나 경험이 없으면 계획을 만들지 않는다`() {
        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "axis")),
            AssessmentPlanFactory.create(profile().copy(axis = null), null),
        )
        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "experience")),
            AssessmentPlanFactory.create(profile().copy(experience = null), null),
        )
    }

    @Test
    fun `run 시작 값은 측정 종류와 목표 없는 goalSnapshot과 체크인 없음이다`() {
        val plan = plan(profile(axis = Axis.DURATION, goal = null))

        val request =
            (AssessmentStartMapper.toStartRequest(plan, RunMode.PHONE, PhonePosition.POCKET) as DomainResult.Success)
                .value

        assertEquals(RunKind.ASSESSMENT, request.kind)
        assertEquals(GoalSnapshotKind.ASSESSMENT, request.goalSnapshot?.kind)
        assertNull(request.goalSnapshot?.goal)
        assertEquals(AssessmentConfiguration.COMFORTABLE, request.goalSnapshot?.assessmentConfiguration)
        assertEquals(90L * 60_000, request.goalSnapshot?.safetyLimitMs)
        assertNull(request.goalSnapshot?.ladderId)
        assertNull(request.goalSnapshot?.stageNumber)
        assertNull(request.checkIn)
        assertEquals(PhonePosition.POCKET, request.phonePosition)
        assertEquals(DomainResult.Success(request.goalSnapshot!!), request.goalSnapshot!!.validate())
    }

    @Test
    fun `워치 단독 측정은 거절한다`() {
        val plan = plan(profile())

        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "mode")),
            AssessmentStartMapper.toStartRequest(plan, RunMode.WATCH, null),
        )
    }

    @Test
    fun `휴대폰만 측정은 휴대 위치가 있어야 하고 휴대폰과 워치는 위치를 비운다`() {
        val plan = plan(profile())

        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.REQUIRED, "phonePosition")),
            AssessmentStartMapper.toStartRequest(plan, RunMode.PHONE, null),
        )
        val watch =
            AssessmentStartMapper.toStartRequest(plan, RunMode.PHONE_WATCH, PhonePosition.HAND)
                as DomainResult.Success
        assertNull(watch.value.phonePosition)
    }

    private fun stage() =
        StageState(
            userId = userId,
            currentStageNumber = 3,
            reachedAt = Instant.parse("2026-10-01T00:00:00Z"),
            axis = Axis.DURATION,
            maintenanceGoal = Goal(Axis.DURATION, durationMs = 900_000),
            challengeGoal = Goal(Axis.DURATION, durationMs = 1_020_000),
            targetPace = PaceRange(400.0, 430.0),
            ladderId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000016")),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = 600_000),
            assessmentId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000017")),
            weeklyCompletedRuns = 0,
            belongingWeek = LocalDate.parse("2026-09-28"),
        )
}
