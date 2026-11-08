package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.report.judge.PaceJudgementChartBuilder

/** 004가 최신 여정·승급 상태로 계산한 안내. 009는 스테이지 목표를 다시 비교하지 않는다. */
fun interface ResultLevelGuideSource {
    suspend fun evaluate(run: RunRecord, paceCriteriaMet: Boolean): ResultLevelGuide?

    companion object {
        val None = ResultLevelGuideSource { _, _ -> null }
    }
}

/** 저장된 비율과 같은 판정 창의 깊이 가드만 확인한다. 확정 report를 다시 판정하거나 쓰지 않는다. */
fun RunRecord.paceCriteriaMet(rules: ReportRules): Boolean {
    val report = report ?: return false
    if ((report.inRangeTimeRatio ?: return false) < rules.passRatio) return false
    return PaceJudgementChartBuilder.build(start, tracking, report.elevationProfile, rules, kind, report.ruleVersion)?.collapsed == false
}
