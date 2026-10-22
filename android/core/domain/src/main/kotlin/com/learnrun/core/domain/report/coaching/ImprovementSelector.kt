package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.InRangeRatio
import com.learnrun.core.domain.report.judge.SplitPaceVariationResult

/** 고칠 점을 고를 때 쓰는 판정 결과. [inRange]는 비율을 계산하지 않은 기록(측정·짧은 기록·인터벌)이면 null이다. */
data class ImprovementInput(
    val kind: RunKind,
    val fatigueSignals: List<FatigueSignal>,
    val fatigue: FatigueEvaluation?,
    val splitPaceVariation: SplitPaceVariationResult?,
    val inRange: InRangeRatio?,
    val rules: ReportRules,
)

/**
 * 다음에 고칠 점 하나를 고른다(FR-017, SC-003). 항상 정확히 하나를 돌려준다.
 * 스토리 3(T057)에서 피로 → 큰 변동 폭 → 범위 밖 시간 순 선택기로 바꾸기 전까지는 [Default]가 `report.fix.none`을 넣는다.
 */
fun interface ImprovementSelector {
    fun select(input: ImprovementInput): Improvement

    companion object {
        const val NONE_PHRASE_KEY = "report.fix.none"

        /** 기본 문구 하나("지금처럼 달려요"). */
        val Default = ImprovementSelector { Improvement(ImprovementKind.NONE, NONE_PHRASE_KEY, emptyMap()) }
    }
}
