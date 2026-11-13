package com.learnrun.core.data.records

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.MeasurementResultEntity
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementType
import org.junit.Assert.assertEquals
import java.time.Instant

/**
 * run을 측정으로 바꾸고 무효 판정 행을 둔다(S15P31E104-579). 이미 측정 행이 있으면 그 행을 무효로 바꾼다.
 * run_id가 unique라 새 id로 upsert하면 아무 일도 일어나지 않을 수 있어서다.
 */
internal suspend fun LearnRunDatabase.markInvalidMeasurement(
    runId: String,
    userId: String,
) {
    openHelper.writableDatabase.execSQL("UPDATE runs SET kind = 'ASSESSMENT' WHERE id = ?", arrayOf(runId))
    if (stageDao().getMeasurementByRun(runId) == null) {
        stageDao().upsertMeasurements(listOf(invalidMeasurementFor(runId, userId)))
    } else {
        openHelper.writableDatabase.execSQL("UPDATE measurement_results SET valid = 0 WHERE run_id = ?", arrayOf(runId))
    }
    assertEquals(false, stageDao().getMeasurementByRun(runId)?.valid)
}

/** 기존 run을 무효 측정으로 표시하는 측정 결과 행. */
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
