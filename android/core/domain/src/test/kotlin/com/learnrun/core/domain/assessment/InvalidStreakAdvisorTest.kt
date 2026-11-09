package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.InvalidTip
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// T046: 마지막 유효 측정 뒤 이어진 무효 측정 안내(FR-021, research R12)
class InvalidStreakAdvisorTest {
    private val base = Instant.parse("2026-10-13T00:00:00Z")

    private fun result(
        n: Int,
        valid: Boolean = false,
        reason: String? = InvalidReason.SHORT_DISTANCE.name,
        endReason: MeasurementEndReason = MeasurementEndReason.USER,
        // 거리 부족은 이동 10분을 채운 뒤에만 나온다(FR-009).
        sustainedMs: Long = 600_000,
    ) = MeasurementResult(
        id = Id(UUID.fromString("ffffffff-ffff-4fff-8fff-%012d".format(n))),
        userId = Id(UUID.fromString("ffffffff-ffff-4fff-8fff-000000000999")),
        runId = Id(UUID.fromString("ffffffff-ffff-4fff-8fff-%012d".format(100 + n))),
        type = MeasurementType.FIRST,
        configuration = AssessmentConfiguration.COMFORTABLE,
        sustainedMs = sustainedMs,
        distanceMeters = 250.0,
        comfortablePaceSecPerKm = 800.0,
        endReason = endReason,
        perceivedExertion = if (valid) 3 else null,
        valid = valid,
        invalidReason = if (valid) null else reason,
        measuredAt = base.plusSeconds(3_600L * n),
        axis = Axis.DURATION,
        goal = null,
        estimatedTargetTimeMs = null,
    )

    @Test
    fun `마지막 측정이 유효하면 안내가 없다`() {
        assertNull(InvalidStreakAdvisor.advise(listOf(result(1), result(2, valid = true))))
        assertNull(InvalidStreakAdvisor.advise(emptyList()))
    }

    @Test
    fun `무효 한 번은 사유에 맞는 해결 방법을 강조 없이 준다`() {
        assertEquals(
            InvalidAdvice(streak = 1, dominantReason = InvalidReason.SHORT_DISTANCE, emphasis = false, tip = InvalidTip.RUN_FARTHER),
            InvalidStreakAdvisor.advise(listOf(result(1))),
        )
        assertEquals(
            InvalidTip.RUN_LONGER,
            InvalidStreakAdvisor.advise(listOf(result(1, reason = "SHORT_MOVING_TIME", sustainedMs = 590_000)))?.tip,
        )
        assertEquals(InvalidTip.ENABLE_PERMISSION, InvalidStreakAdvisor.advise(listOf(result(1, reason = "PERMISSION_REVOKED")))?.tip)
    }

    @Test
    fun `신호 불량이 세 번 이어지면 하늘이 트인 곳 안내를 강조한다`() {
        val advice = InvalidStreakAdvisor.advise((1..3).map { result(it, reason = "POOR_GPS") })

        assertEquals(InvalidAdvice(3, InvalidReason.POOR_GPS, emphasis = true, tip = InvalidTip.OPEN_SKY), advice)
    }

    // 강조 문구는 걷기·달리기 섞기를 권하지 않고 "걸어서라도 10분 동안 멈추지 말아요"다(T140). 측정 구성은 바꾸지 않는다.
    @Test
    fun `멈춰서 시간이나 거리가 모자란 일이 세 번 이어지면 걷기는 멈춤이 아니라고 강조한다`() {
        val advice = InvalidStreakAdvisor.advise((1..3).map { result(it, endReason = MeasurementEndReason.STOP) })

        assertEquals(InvalidAdvice(3, InvalidReason.SHORT_DISTANCE, emphasis = true, tip = InvalidTip.WALKING_IS_NOT_STOP), advice)
    }

    @Test
    fun `9분 50초에 멈춰 이동 시간이 모자란 일이 세 번 이어지면 걷기는 멈춤이 아니라고 강조한다`() {
        val shortTime =
            (1..3).map {
                result(it, reason = "SHORT_MOVING_TIME", endReason = MeasurementEndReason.STOP, sustainedMs = 590_000)
            }

        assertEquals(
            InvalidAdvice(3, InvalidReason.SHORT_MOVING_TIME, emphasis = true, tip = InvalidTip.WALKING_IS_NOT_STOP),
            InvalidStreakAdvisor.advise(shortTime),
        )
        // 멈추지 않고 스스로 끝낸 9분 50초는 더 오래 달리라는 안내다.
        assertEquals(
            InvalidTip.RUN_LONGER,
            InvalidStreakAdvisor.advise((1..3).map { result(it, reason = "SHORT_MOVING_TIME", sustainedMs = 590_000) })?.tip,
        )
    }

    @Test
    fun `마지막 유효 측정 앞의 무효는 세지 않고 측정 시각 순으로 센다`() {
        val history = listOf(result(5), result(1), result(2), result(3, valid = true), result(4))

        assertEquals(2, InvalidStreakAdvisor.advise(history)?.streak)
    }

    @Test
    fun `가장 많이 나온 사유를 고르고 같으면 최근 사유를 고른다`() {
        val mostly = listOf(result(1, reason = "POOR_GPS"), result(2, reason = "POOR_GPS"), result(3))
        val tie = listOf(result(1, reason = "POOR_GPS"), result(2))

        assertEquals(InvalidReason.POOR_GPS, InvalidStreakAdvisor.advise(mostly)?.dominantReason)
        assertEquals(InvalidReason.SHORT_DISTANCE, InvalidStreakAdvisor.advise(tie)?.dominantReason)
    }

    @Test
    fun `003 코드가 아닌 옛 무효 사유는 사유 없이 일반 안내를 준다`() {
        val advice = InvalidStreakAdvisor.advise(listOf(result(1, reason = "TOO_SHORT")))

        assertEquals(InvalidAdvice(1, null, emphasis = false, tip = InvalidTip.RUN_LONGER), advice)
    }
}
