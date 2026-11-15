package com.learnrun.feature.report

import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import com.learnrun.feature.report.ResultFixtures.STARTED_AT
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T109·T144: 결과 화면 상태의 판정 그래프(FR-041). 판정 값이 있는 기록 유지·기록 도전만 그린다.
class PaceFlowStateTest {
    private val tracking = ReportTracks.tracking(ReportTracks.route(STARTED_AT, List(60) { Leg(30, 447.0) })).copy(completed = true)

    private fun paceFlow(record: com.learnrun.core.domain.model.run.RunRecord) =
        (ResultFixtures.ready(record = record) as ResultUiState.Ready).paceFlow

    @Test
    fun `판정 값이 있는 기록 유지 러닝은 3분·5분 평균 선과 두 기준선이 있다`() {
        val model = paceFlow(ResultFixtures.record(tracking = tracking))

        assertNotNull(model)
        assertEquals(30, model!!.points.size)
        assertEquals(30, model.longPoints.size)
        assertNotNull(model.keepLimitSecPerKm)
        assertNotNull(model.collapseLimitSecPerKm)
        assertTrue(model.collapseLimitSecPerKm!! > model.keepLimitSecPerKm!!)
    }

    @Test
    fun `판정 값이 없으면 판정 그래프가 없다`() {
        assertNull(paceFlow(ResultFixtures.record(tracking = tracking, report = ResultFixtures.report(ratio = null, passed = null))))
        assertNull(paceFlow(ResultFixtures.record(tracking = tracking, report = null)))
    }

    @Test
    fun `옛 규칙으로 판정한 기록은 1분 창 선만 그린다`() {
        val old = ResultFixtures.report().copy(ruleVersion = "report-1.0.0")
        val model = paceFlow(ResultFixtures.record(kind = RunKind.MAINTENANCE, tracking = tracking, report = old))

        assertEquals(30, model!!.points.size)
        assertTrue(model.longPoints.isEmpty())
        assertNull(model.keepLimitSecPerKm)
        assertNull(model.collapseLimitSecPerKm)
    }
}
