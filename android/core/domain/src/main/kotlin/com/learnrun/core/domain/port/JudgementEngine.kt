package com.learnrun.core.domain.port

import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunStartSnapshot

/** 009 report 계산 port. 통과는 범위 안 비율로 정한다. */
interface JudgementEngine {
    fun evaluate(
        start: RunStartSnapshot,
        tracking: TrackingResult,
        ruleVersion: String,
    ): ReportResult
}

/** report 영역 보충 값. 009가 보조값을 더한다. */
data class ReportResult(
    val report: Report,
)
