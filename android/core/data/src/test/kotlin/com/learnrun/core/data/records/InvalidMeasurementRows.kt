package com.learnrun.core.data.records

import com.learnrun.core.data.db.entity.MeasurementResultEntity
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementType
import java.time.Instant

/** 기존 run을 무효 측정으로 표시하는 측정 결과 행(S15P31E104-579). */
internal fun invalidMeasurementFor(
    runId: String,
    userId: String,
) = MeasurementResultEntity(
    id = "invalid-$runId",
    userId = userId,
    runId = runId,
    type = MeasurementType.FIRST,
    configuration = AssessmentConfiguration.COMFORTABLE,
    sustainedMs = 583_000,
    distanceMeters = 1_370.0,
    comfortablePaceSecPerKm = null,
    endReason = MeasurementEndReason.USER,
    perceivedExertion = null,
    valid = false,
    invalidReason = "SHORT_MOVING_TIME",
    measuredAt = Instant.parse("2026-10-23T00:00:00Z"),
    axis = Axis.DURATION,
    goal = null,
    estimatedTargetTimeMs = null,
)
