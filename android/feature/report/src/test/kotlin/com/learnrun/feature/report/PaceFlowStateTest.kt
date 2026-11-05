package com.learnrun.feature.report

import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import com.learnrun.feature.report.ResultFixtures.STARTED_AT
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// T109: 결과 화면 상태의 판정 그래프(FR-041). 판정 값이 있는 기록 유지·기록 도전만 그린다.
class PaceFlowStateTest {
    private val tracking = ReportTracks.tracking(ReportTracks.route(STARTED_AT, List(60) { Leg(30, 447.0) })).copy(completed = true)

    private fun paceFlow(record: com.learnrun.core.domain.model.run.RunRecord) =
        (ResultFixtures.ready(record = record) as ResultUiState.Ready).paceFlow

    @Test
    fun `판정 값이 있는 기록 유지 러닝은 출발 3분을 뺀 판정 그래프가 있다`() {
        val model = paceFlow(ResultFixtures.record(tracking = tracking))

        assertNotNull(model)
        assertEquals(30, model!!.points.size)
        assertEquals(3.0, model.startExcludedUntilMinute!!, 1e-6)
        assertNotNull(model.trend)
    }

    @Test
    fun `판정 값이 없거나 인터벌 기록이면 판정 그래프가 없다`() {
        assertNull(paceFlow(ResultFixtures.record(tracking = tracking, report = ResultFixtures.report(ratio = null, passed = null))))
        assertNull(paceFlow(ResultFixtures.record(tracking = tracking, report = null)))
        assertNull(paceFlow(ResultFixtures.intervalRecord()))
    }

    @Test
    fun `옛 규칙으로 판정한 기록은 출발 구간 없이 1분 창으로 그린다`() {
        val old = ResultFixtures.report().copy(ruleVersion = "report-1.0.0")
        val model = paceFlow(ResultFixtures.record(kind = RunKind.MAINTENANCE, tracking = tracking, report = old))

        assertNull(model!!.startExcludedUntilMinute)
        assertEquals(30, model.points.size)
    }
}
