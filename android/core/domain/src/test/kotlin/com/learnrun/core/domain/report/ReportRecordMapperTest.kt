package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.report.ReportGoldenSampleId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T036: ReportResult → 001 1.1.0 report 영역 + ReportDetail.
class ReportRecordMapperTest {
    private val clock = ReportGoldenSamples.clock()
    private val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G06_RECORD_FAIL)
    private val profile = ElevationProfile("copernicus-glo30", listOf(ElevationPoint(0.0, 10.0), ElevationPoint(10.0, null)), clock.now())
    private val result =
        ReportJudgementEngine(clock)
            .evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)
            .copy(
                elevationProfile = profile,
                recommendation = Recommendation(RecommendationKind.MAINTENANCE, "BELOW_THRESHOLD", null, null),
                improvement = Improvement(ImprovementKind.SLOW, "report.fix.slow", mapOf("slowOutRatio" to 0.2)),
            )

    @Suppress("DEPRECATION")
    @Test
    fun `report 영역에 1_1_0 필드를 채우고 deprecated 초 단위 변동 폭은 비운다`() {
        val report = ReportRecordMapper.toReport(result)

        assertEquals(result.inRangeTimeRatio, report.inRangeTimeRatio)
        assertEquals(result.splitPaceCv, report.splitPaceCv)
        assertNull(report.splitPaceVariationSecPerKm)
        assertEquals(false, report.passed)
        assertEquals(result.calories, report.calories)
        assertEquals(1_880_000L, report.targetDistanceMeasurement!!.movingMs)
        assertEquals(result.improvement, report.improvement)
        assertEquals(GapSource.NONE, report.gapSource)
        assertEquals(profile, report.elevationProfile)
        assertEquals(result.recommendation, report.recommendation)
        assertEquals("report-1.2.0", report.ruleVersion)
        assertNull(report.perceivedExertion)
        assertTrue(report.validate() is DomainResult.Success)
    }

    @Test
    fun `이미 고른 체감 강도는 넘기면 그대로 남는다`() {
        assertEquals(4, ReportRecordMapper.toPortResult(result, perceivedExertion = 4).report.perceivedExertion)
    }

    @Test
    fun `나머지 보조값은 ReportDetail로 옮긴다`() {
        val detail = ReportRecordMapper.toDetail(result)

        assertEquals(result.runId, detail.runId)
        assertNull(detail.judgementSkippedReason)
        assertEquals(result.inRangeMs, detail.inRangeMs)
        assertEquals(result.judgedMs, detail.judgedMs)
        assertEquals(result.fastOutMs, detail.fastOutMs)
        assertEquals(result.slowOutMs, detail.slowOutMs)
        assertEquals(result.durationGoalAchieved, detail.durationGoalAchieved)
        assertEquals(clock.now(), detail.finalizedAt)
        assertNull(detail.recommendationClosedAt)
    }
}
