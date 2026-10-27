package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report

/**
 * 010 AI 피드백이 읽는 009 결과(contracts/result-values.md "010이 읽는 값"). 010은 이 값과 어긋나는 다음 행동을 권하는 문장을 버린다(010 FR-012).
 * 001 report 영역만 읽고 다시 계산하지 않는다. 고칠 점·추천이 없는 1.0.0 기록은 그 값이 null이다.
 * 피로 고칠 점의 대표 원인은 001 `Improvement`에 없어서 010은 008 `ImprovementHint.primaryCause`를 따로 읽는다.
 */
data class ReportForFeedback(
    val inRangeTimeRatio: Double?,
    val passed: Boolean?,
    val improvement: ImprovementValue?,
    val recommendation: RecommendationValue?,
) {
    data class ImprovementValue(
        val kind: ImprovementKind,
        val phraseKey: String,
        val numbers: Map<String, Double>,
    )

    /** [reason]은 [RecommendationReason]을 `,`로 이은 문자열이거나 null이다. */
    data class RecommendationValue(
        val kind: RecommendationKind,
        val reason: String?,
    )

    companion object {
        fun from(report: Report): ReportForFeedback =
            ReportForFeedback(
                inRangeTimeRatio = report.inRangeTimeRatio,
                passed = report.passed,
                improvement = report.improvement?.let { ImprovementValue(it.kind, it.phraseKey, it.numbers) },
                recommendation = report.recommendation?.let { RecommendationValue(it.kind, it.reason) },
            )
    }
}
