package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

// T085: 짧은 기록 전송 보류 대상(FR-006, research 15절). 기준은 500m·3분(초안 값)이고 경계값은 짧은 기록이 아니다.
class ShortRunPolicyTest {
    private fun ended(
        distanceMeters: Double,
        movingMs: Long,
        completed: Boolean? = false,
        reason: TrackingEndReason = TrackingEndReason.USER,
    ): Tracking =
        Tracking.empty().copy(
            endedAt = Instant.parse("2026-10-21T06:00:00Z"),
            elapsedMs = movingMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            trackingEndReason = reason,
            completed = completed,
        )

    // 2026-11-06: 워밍업 3분(008 warmupExcludeMs)을 못 채운 기록은 저장하지 않는다. 거리만 짧은 기록은 그대로 보류하고 묻는다.
    @Test
    fun `이동 3분 미만이면 저장하지 않는다`() {
        assertEquals(180_000L, ShortRunPolicy.DISCARD_BELOW_MOVING_MS)
        assertTrue(ShortRunPolicy.shouldDiscard(RunKind.MAINTENANCE, ended(1_200.0, 179_999)))
        assertTrue(ShortRunPolicy.shouldDiscard(RunKind.CHALLENGE, ended(100.0, 30_000)))
    }

    // 019 R5: 이동 시간은 멈춘 시간을 뺀 값이다. 워밍업 3분은 실제로 움직인 시간으로 센다(008 워밍업 제외와 같은 기준).
    @Test
    fun `멈춘 시간을 빼고 이동 3분이 안 되면 경과가 길어도 저장하지 않는다`() {
        val waited = ended(400.0, 150_000).copy(elapsedMs = 330_000)
        assertTrue(ShortRunPolicy.shouldDiscard(RunKind.MAINTENANCE, waited))

        val ran = ended(800.0, 180_000).copy(elapsedMs = 360_000)
        assertFalse(ShortRunPolicy.shouldDiscard(RunKind.MAINTENANCE, ran))
        assertFalse(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ran))
    }

    @Test
    fun `이동 3분 경계와 거리만 짧은 기록은 지우지 않고 보류한다`() {
        assertFalse(ShortRunPolicy.shouldDiscard(RunKind.MAINTENANCE, ended(300.0, 180_000)))
        assertTrue(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(300.0, 180_000)))
    }

    @Test
    fun `측정·목표 달성·시작 실패 기록은 짧아도 지우지 않는다`() {
        assertFalse(ShortRunPolicy.shouldDiscard(RunKind.ASSESSMENT, ended(100.0, 30_000)))
        assertFalse(ShortRunPolicy.shouldDiscard(RunKind.MAINTENANCE, ended(300.0, 120_000, completed = true)))
        assertFalse(ShortRunPolicy.shouldDiscard(RunKind.MAINTENANCE, ended(0.0, 0, reason = TrackingEndReason.START_FAILED)))
    }

    // S15P31E104-575: 종료 확인 카드가 쓰는 판단은 끝난 기록의 shouldDiscard와 같은 기준이다.
    @Test
    fun `목표 전에 지금 끝내면 지우는지는 shouldDiscard와 같은 기준이다`() {
        assertTrue(ShortRunPolicy.discardsBeforeGoal(RunKind.MAINTENANCE, 179_999))
        assertTrue(ShortRunPolicy.discardsBeforeGoal(RunKind.CHALLENGE, 30_000))
        assertFalse(ShortRunPolicy.discardsBeforeGoal(RunKind.MAINTENANCE, 180_000))
        assertFalse(ShortRunPolicy.discardsBeforeGoal(RunKind.ASSESSMENT, 30_000))
    }

    @Test
    fun `거리 500m 미만이면 이동 시간이 길어도 보류한다`() {
        assertTrue(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(499.9, 600_000)))
    }

    @Test
    fun `이동 3분 미만이면 거리가 길어도 보류한다`() {
        assertTrue(ShortRunPolicy.shouldHold(RunKind.CHALLENGE, ended(1_200.0, 179_999)))
    }

    @Test
    fun `거리 500m·이동 3분 경계는 짧은 기록이 아니다`() {
        assertFalse(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(500.0, 180_000)))
    }

    @Test
    fun `004 배치 목표를 채운 짧은 기록은 보류하지 않는다`() {
        assertFalse(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(300.0, 120_000, completed = true)))
        // 목표 미달성(false)과 판정 전(null)은 보류한다.
        assertTrue(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(300.0, 120_000, completed = null)))
    }

    @Test
    fun `측정은 짧아도 003 유효 기준을 따르므로 보류하지 않는다`() {
        assertFalse(ShortRunPolicy.shouldHold(RunKind.ASSESSMENT, ended(100.0, 30_000)))
    }

    @Test
    fun `시작 실패로 끝난 기록은 보류하지 않는다`() {
        assertFalse(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(0.0, 0, reason = TrackingEndReason.START_FAILED)))
    }

    @Test
    fun `진행 중 tracking은 보류 대상이 아니다`() {
        assertFalse(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(100.0, 30_000).copy(endedAt = null, trackingEndReason = null)))
    }

    @Test
    fun `기준값은 규칙 값으로 바꿀 수 있다`() {
        val rules = ShortRunRules(minDistanceMeters = 1_000.0, minMovingMs = 60_000)
        assertTrue(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(800.0, 600_000), rules))
        assertFalse(ShortRunPolicy.shouldHold(RunKind.MAINTENANCE, ended(1_000.0, 60_000), rules))
    }
}
