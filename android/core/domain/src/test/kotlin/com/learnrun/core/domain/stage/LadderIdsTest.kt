package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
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
}
