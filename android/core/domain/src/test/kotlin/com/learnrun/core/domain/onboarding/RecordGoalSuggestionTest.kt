package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** 설정에서 RECORD 목표 기록을 비울 때 보여 주는 추천값(spec Edge Case, research R9). */
class RecordGoalSuggestionTest {
    private val estimated = Duration.ofMinutes(32).toMillis()

    private fun measurement(
        targetDistanceMeters: Double = 5_000.0,
        estimatedTargetTimeMs: Long? = estimated,
        valid: Boolean = true,
    ): MeasurementResult =
        MeasurementResult(
            id = Id(UUID.fromString("00000000-0000-4000-8000-000000000001")),
            userId = Id(UUID.fromString("00000000-0000-4000-8000-000000000002")),
            runId = Id(UUID.fromString("00000000-0000-4000-8000-000000000003")),
            type = MeasurementType.FIRST,
            configuration = AssessmentConfiguration.COMFORTABLE,
            sustainedMs = Duration.ofMinutes(20).toMillis(),
            distanceMeters = 3_200.0,
            comfortablePaceSecPerKm = 375.0,
            endReason = MeasurementEndReason.USER,
            perceivedExertion = if (valid) 3 else null,
            valid = valid,
            invalidReason = if (valid) null else "TOO_SHORT",
            measuredAt = Instant.parse("2026-10-19T00:00:00Z"),
            axis = Axis.RECORD,
            goal = Goal(Axis.RECORD, distanceMeters = targetDistanceMeters),
            estimatedTargetTimeMs = estimatedTargetTimeMs,
        )

    @Test
    fun `측정 목표 거리와 입력 목표 거리가 같으면 측정 때 계산한 예상 기록을 그대로 추천한다`() {
        assertEquals(estimated, RecordGoalSuggestion.suggest(measurement(), targetDistanceMeters = 5_000.0))
    }

    @Test
    fun `측정 전이면 추천하지 않는다`() {
        assertNull(RecordGoalSuggestion.suggest(null, targetDistanceMeters = 5_000.0))
    }

    @Test
    fun `목표 거리가 다르면 추천하지 않는다`() {
        assertNull(RecordGoalSuggestion.suggest(measurement(), targetDistanceMeters = 10_000.0))
    }

    @Test
    fun `예상 기록이 없으면 추천하지 않는다`() {
        assertNull(RecordGoalSuggestion.suggest(measurement(estimatedTargetTimeMs = null), targetDistanceMeters = 5_000.0))
    }

    @Test
    fun `유효하지 않은 측정은 쓰지 않는다`() {
        assertNull(RecordGoalSuggestion.suggest(measurement(valid = false), targetDistanceMeters = 5_000.0))
    }
}
