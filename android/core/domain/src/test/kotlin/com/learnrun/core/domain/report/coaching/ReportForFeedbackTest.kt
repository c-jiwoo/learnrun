package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

// T060: 010이 읽는 ReportForFeedback(contracts/result-values.md "010이 읽는 값").
class ReportForFeedbackTest {
    @Suppress("DEPRECATION")
    private fun report(
        improvement: Improvement? = Improvement(ImprovementKind.SLOW, "report.fix.slow", mapOf("slowOutRatio" to 0.2)),
        recommendation: Recommendation? =
            Recommendation(RecommendationKind.MAINTENANCE, "RPE_HIGH,NOT_CHALLENGE", "ACKNOWLEDGED", Instant.parse("2026-10-20T06:10:00Z")),
    ) = Report(
        perceivedExertion = 5,
        inRangeTimeRatio = 0.8,
        splitPaceVariationSecPerKm = null,
        splitPaceCv = 0.03,
        passed = true,
        calories = null,
        targetDistanceMeasurement = null,
        recommendation = recommendation,
        ruleVersion = "report-1.0.0",
        improvement = improvement,
        gapSource = GapSource.DEVICE,
        elevationProfile = null,
    )

    @Test
    fun `수준 안내가 있으면 AI 입력도 기록 도전이고 억제 사유는 없다`() {
        val guide =
            com.learnrun.core.domain.stage.ResultLevelGuide(
                com.learnrun.core.domain.stage.ResultLevelKind.CAN_CLEAR_HIGHER,
                7,
                null,
            )
        val recommendation =
            RecommendationPolicy.recommend(
                RecommendationInput(
                    com.learnrun.core.domain.model.run.RunKind.MAINTENANCE,
                    0.8,
                    false,
                    null,
                    null,
                    guide,
                ),
            )
        val feedback = ReportForFeedback.from(report(recommendation = recommendation))
        assertEquals(RecommendationKind.CHALLENGE, feedback.recommendation!!.kind)
        assertNull(feedback.recommendation!!.reason)
    }

    @Test
    fun `report 영역에서 비율 통과 고칠 점 추천만 옮긴다`() {
        val feedback = ReportForFeedback.from(report())

        assertEquals(
            ReportForFeedback(
                inRangeTimeRatio = 0.8,
                passed = true,
                improvement = ReportForFeedback.ImprovementValue(ImprovementKind.SLOW, "report.fix.slow", mapOf("slowOutRatio" to 0.2)),
                recommendation = ReportForFeedback.RecommendationValue(RecommendationKind.MAINTENANCE, "RPE_HIGH,NOT_CHALLENGE"),
            ),
            feedback,
        )
    }

    @Test
    fun `고칠 점이나 추천이 없는 1_0_0 기록은 그 값을 null로 둔다`() {
        val feedback = ReportForFeedback.from(report(improvement = null, recommendation = null))

        assertNull(feedback.improvement)
        assertNull(feedback.recommendation)
        assertEquals(0.8, feedback.inRangeTimeRatio)
    }
}
