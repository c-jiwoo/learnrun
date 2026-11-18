package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class LadderIdsTest {
    private val userId = Id(UUID.fromString("00000000-0000-4000-8000-000000000001"))
    private val basisId = Id(UUID.fromString("00000000-0000-4000-8000-000000000002"))
    private val expectedId = Id(UUID.fromString("1d1c3f5f-6b70-51b4-9fe1-5ee0b649ce48"))

    @Test
    fun `기존 namespace와 사용자 콜론 근거 이름의 고정 벡터를 유지한다`() {
        assertEquals(expectedId, LadderIds.create(userId, basisId))
    }

    @Test
    fun `생성한 식별자는 UUID 버전 5와 RFC variant다`() {
        val id = LadderIds.create(userId, basisId).value

        assertEquals(5, id.version())
        assertEquals(2, id.variant())
    }

    @Test
    fun `동일한 입력은 반복해도 같은 식별자를 만든다`() {
        repeat(10) {
            assertEquals(expectedId, LadderIds.create(Id(userId.value), Id(basisId.value)))
        }
    }

    @Test
    fun `사용자나 근거가 다르면 식별자가 다르다`() {
        val otherId = Id(UUID.fromString("00000000-0000-4000-8000-000000000003"))

        assertNotEquals(expectedId, LadderIds.create(otherId, basisId))
        assertNotEquals(expectedId, LadderIds.create(userId, otherId))
        assertNotEquals(expectedId, LadderIds.create(basisId, userId))
    }

    @ParameterizedTest
    @EnumSource(LadderSource::class, names = ["FIRST_ASSESSMENT", "REASSESSMENT", "GOAL_CHANGE"])
    fun `계산기는 모든 출발 근거에서 기존 식별자를 유지한다`(source: LadderSource) {
        val basis =
            when (source) {
                LadderSource.FIRST_ASSESSMENT, LadderSource.REASSESSMENT -> {
                    LadderBasis(userId, ladderReservationId = basisId, basisMeasurementId = Id(UUID(0, 3)))
                }

                LadderSource.GOAL_CHANGE -> {
                    LadderBasis(userId, goalChangeReservationId = basisId, basisRunId = Id(UUID(0, 4)))
                }

                LadderSource.NEXT_JOURNEY, LadderSource.LEGACY_RESET -> {
                    error("stage-1.x 계산기 대상이 아니다")
                }
            }
        val clock =
            object : Clock {
                override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
        val ladder =
            LadderCalculator().create(
                source = source,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                firstGoal = Goal(axis = Axis.DURATION, durationMs = 1_200_000L),
                firstPace = PaceRange(345.0, 375.0),
                firstStageNumber = if (source == LadderSource.FIRST_ASSESSMENT) 1 else 9,
                basis = basis,
                clock = clock,
            )

        assertEquals(expectedId, ladder.id)
        assertEquals(LadderIds.create(userId, basisId), ladder.id)
    }

    @Test
    fun `기존 계정 처리 여정 id는 서버와 같은 legacy-reset 이름이고 측정 근거 id와 다르다`() {
        val measurementId = Id(UUID.fromString("00000000-0000-4000-8000-000000000003"))

        assertEquals("legacy-reset:$measurementId", LadderIds.legacyResetBasis(measurementId))
        // 서버 StageIds.legacyReset과 같은 이름 "userId:legacy-reset:measurementId"를 Python uuid5로 따로 구한 값이다.
        assertEquals(Id(UUID.fromString("4eb5c0cc-8b2f-5833-9db6-76b03ea428d1")), LadderIds.legacyResetId(userId, measurementId))
        assertNotEquals(LadderIds.create(userId, measurementId), LadderIds.legacyResetId(userId, measurementId))
        assertEquals(5, LadderIds.legacyResetId(userId, measurementId).value.version())
    }

    @Test
    fun `여정 목표 변경 id는 이전 여정과 축 고정값 최종 목표로 정해지고 서버 이름과 같다`() {
        val previous = basisId
        val duration = ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), null)

        // 서버 StageIds.profileChange(previous, profileTarget)와 같은 이름을 Python uuid5로 따로 구한 값이다.
        assertEquals(Id(UUID.fromString("71e7b819-0353-54e7-99e7-04fefd864d02")), LadderIds.profileChangeId(previous, duration))
        assertEquals(
            Id(UUID.fromString("74b8c42a-6b61-53a8-a4c7-5115b2c7be82")),
            LadderIds.profileChangeId(previous, ProfileStageTarget(Axis.DURATION, null, null)),
        )
        assertEquals(
            Id(UUID.fromString("95d7e261-b5fa-5c45-8e28-4a7c5de9fbfc")),
            LadderIds.profileChangeId(previous, ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0), null)),
        )
        val record = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 3_000_000)
        assertEquals(
            Id(UUID.fromString("43322fb0-80e8-5b25-93e5-fef47b838624")),
            LadderIds.profileChangeId(previous, ProfileStageTarget(Axis.DISTANCE, record, null)),
        )
        // 이전 RECORD 목표는 같은 거리 고정 + 목표 기록으로 본다.
        val legacyRecord = ProfileStageTarget(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 10_000.0, targetTimeMs = 3_000_000), 10_000.0)
        assertEquals(
            LadderIds.profileChangeId(previous, ProfileStageTarget(Axis.DISTANCE, record, null)),
            LadderIds.profileChangeId(previous, legacyRecord),
        )
    }

    @Test
    fun `최종 목표만 바뀌어도 다른 id이고 같은 여정에서 다시 하면 같은 id다`() {
        val previous = basisId
        val first = ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), null)
        val otherFinal = first.copy(goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0))
        val noFinal = first.copy(goal = Goal(Axis.DURATION, durationMs = 1_800_000))

        val ids = listOf(first, otherFinal, noFinal).map { LadderIds.profileChangeId(previous, it) }
        assertEquals(3, ids.toSet().size)
        repeat(3) { assertEquals(ids.first(), LadderIds.profileChangeId(Id(previous.value), first)) }
        // 비어 있는 시간 고정은 30분이고 체중 줄이기도 최종 목표 없는 30분이다(FR-042).
        assertEquals(ids.last(), LadderIds.profileChangeId(previous, ProfileStageTarget(Axis.DURATION, null, null)))
        assertEquals(ids.last(), LadderIds.profileChangeId(previous, ProfileStageTarget.of(Axis.WEIGHT, null, null)))
        // A→B→A로 돌아오면 이전 여정이 달라 다른 id다.
        val back = LadderIds.profileChangeId(LadderIds.create(userId, ids[1]), first)
        assertNotEquals(ids.first(), back)
    }

    @Test
    fun `계산기는 기존 계정 처리 여정을 legacy-reset 근거 id로 만든다`() {
        val measurementId = Id(UUID.fromString("00000000-0000-4000-8000-000000000003"))
        val target = ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000), null)
        val preview =
            DefaultJourneyRules().fromFirstStage(
                JourneyKind.EXTEND,
                Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_970.0),
                PaceRange(438.0, 468.0),
                target,
            )
        val clock =
            object : Clock {
                override fun now(): Instant = Instant.parse("2026-11-07T00:00:00Z")

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
        val ladder =
            LadderCalculator().createJourney(
                plan = preview.plan,
                source = LadderSource.LEGACY_RESET,
                previous = null,
                finalTarget = preview.finalTarget,
                intermediateGoal = preview.intermediateGoal,
                basis = LadderBasis(userId, basisMeasurementId = measurementId),
                clock = clock,
            )

        assertEquals(LadderIds.legacyResetId(userId, measurementId), ladder.id)
        assertEquals(LadderIds.journeyId(ladder.id), ladder.journeyId)
        assertEquals(1, ladder.journeyIndex)
    }
}
