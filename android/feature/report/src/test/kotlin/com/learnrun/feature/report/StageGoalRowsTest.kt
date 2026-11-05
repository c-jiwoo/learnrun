package com.learnrun.feature.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// T111: 기록 유지와 기록 도전은 같은 기준으로 판정한다(009 FR-003·FR-035, report-1.2.0). 결과 화면은 못 채운 조건을 줄로 보인다.
class StageGoalRowsTest {
    private fun header(record: com.learnrun.core.domain.model.run.RunRecord): ResultHeader =
        (ResultFixtures.ready(record = record) as ResultUiState.Ready).header

    @Test
    fun `거리 축 기록 유지는 목표 거리를 채웠는지 줄로 보인다`() {
        val done = ResultFixtures.record(axis = Axis.DISTANCE, tracking = ResultFixtures.tracking(completed = true))
        val stopped =
            ResultFixtures.record(
                axis = Axis.DISTANCE,
                tracking = ResultFixtures.tracking(completed = false),
                report = ResultFixtures.report(ratio = 0.9, passed = false),
            )

        assertEquals(true, header(done).distanceGoalAchieved)
        assertEquals(false, header(stopped).distanceGoalAchieved)
        assertEquals(Verdict.FAILED, header(stopped).verdict)
        // 비율은 기준 이상이지만 실패 이유는 목표 거리다. 깊이 가드 줄을 보이지 않는다.
        assertFalse(header(stopped).paceCollapsed)
    }

    @Test
    fun `시간 축은 기존 목표 시간 줄을 쓰고 거리 줄은 없다`() {
        val record = ResultFixtures.record(axis = Axis.DURATION, tracking = ResultFixtures.tracking(completed = false))

        assertNull(header(record).distanceGoalAchieved)
    }

    @Test
    fun `기록 줄이기 기록 유지는 실측 기록을 그 러닝의 목표 기록과 비교한다`() {
        val base = ResultFixtures.record(kind = RunKind.MAINTENANCE, axis = Axis.RECORD)
        val goal = base.goalSnapshot.goal!!.copy(targetTimeMs = 1_860_000)
        val measurement =
            TargetDistanceMeasurement(base.id, 5_000.0, 1_880_000, ResultFixtures.STARTED_AT, ResultFixtures.STARTED_AT, "report-1.2.0")
        val record =
            base.copy(
                goalSnapshot = base.goalSnapshot.copy(goal = goal),
                report = ResultFixtures.report(ratio = 0.9, passed = false, measurement = measurement),
            )

        val line = header(record).record as RecordLine.Measured
        assertEquals(1_860_000L, line.targetMs)
        assertFalse(line.met)
        assertFalse(header(record).paceCollapsed)
    }
}
