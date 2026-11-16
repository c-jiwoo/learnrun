package com.learnrun.feature.onboarding.settings

import com.learnrun.core.domain.assessment.ExpectedRecord
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

// T199: 설정 목표 칸의 흐린 예상값. 측정 VDOT로 지금 고정값에 맞춰 환산한다(측정 거리와 고정 거리가 달라도).
class GoalPredictionTest {
    private val fiveKmIn30 = measurement(distanceMeters = 5_000.0, sustainedMs = Duration.ofMinutes(30).toMillis())

    @Test
    fun `5km 30분 측정이면 10km 예상 기록을 분 단위로 올려 보인다`() {
        val ms = ExpectedRecord.of(5_000.0, Duration.ofMinutes(30).toMillis(), 10_000.0)
        val expected = (ms + 59_999) / 60_000

        assertEquals(expected, GoalPrediction.recordMinutes(fiveKmIn30, 10_000.0))
        // 1초라도 넘으면 다음 분이다.
        assertTrue(expected * 60_000 >= ms && (expected - 1) * 60_000 < ms)
    }

    @Test
    fun `5km 30분 측정이면 30분 고정의 예상 거리는 0_1km 단위로 내린 5km다`() {
        assertEquals(5_000.0, GoalPrediction.targetDistanceMeters(fiveKmIn30, Duration.ofMinutes(30).toMillis()))
    }

    @Test
    fun `20분 고정이면 예상 거리를 0_1km 아래로 내린다`() {
        val meters = GoalPrediction.targetDistanceMeters(fiveKmIn30, Duration.ofMinutes(20).toMillis())!!

        assertEquals(0.0, meters % 100.0, 1e-6)
        assertTrue(meters < 5_000.0)
    }

    @Test
    fun `측정이 없거나 고정값이 비었거나 무효 측정이면 예상값이 없다`() {
        assertNull(GoalPrediction.recordMinutes(null, 10_000.0))
        assertNull(GoalPrediction.targetDistanceMeters(null, Duration.ofMinutes(30).toMillis()))
        assertNull(GoalPrediction.recordMinutes(fiveKmIn30, null))
        assertNull(GoalPrediction.targetDistanceMeters(fiveKmIn30, null))
        assertNull(GoalPrediction.recordMinutes(fiveKmIn30.copy(valid = false), 10_000.0))
    }

    @Test
    fun `계산할 수 없는 측정이면 예상값이 없다`() {
        val broken = measurement(distanceMeters = 0.0, sustainedMs = Duration.ofMinutes(30).toMillis())

        assertNull(GoalPrediction.recordMinutes(broken, 10_000.0))
        assertNull(GoalPrediction.targetDistanceMeters(broken, Duration.ofMinutes(30).toMillis()))
    }

    private fun measurement(
        distanceMeters: Double,
        sustainedMs: Long,
    ) = MeasurementResult(
        id = Id(UUID.fromString("00000000-0000-4000-8000-000000000010")),
        userId = OnboardingFixtures.USER_ID,
        runId = Id(UUID.fromString("00000000-0000-4000-8000-000000000011")),
        type = MeasurementType.FIRST,
        configuration = AssessmentConfiguration.COMFORTABLE,
        sustainedMs = sustainedMs,
        distanceMeters = distanceMeters,
        comfortablePaceSecPerKm = 360.0,
        endReason = MeasurementEndReason.USER,
        perceivedExertion = 3,
        valid = true,
        invalidReason = null,
        measuredAt = Instant.parse("2026-10-19T00:00:00Z"),
        axis = Axis.DURATION,
        goal = Goal(Axis.DURATION, durationMs = sustainedMs),
        estimatedTargetTimeMs = null,
    )
}
