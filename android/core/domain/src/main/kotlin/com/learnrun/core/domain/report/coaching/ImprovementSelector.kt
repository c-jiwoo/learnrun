package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.InRangeRatio
import com.learnrun.core.domain.report.judge.SplitPaceVariationResult

/**
 * 고칠 점을 고를 때 쓰는 판정 결과. [inRange]는 비율을 계산하지 않은 기록(측정·짧은 기록·인터벌)이면 null이다.
 * [improvementHint]는 008이 첫 `FATIGUE` 신호로 만든 힌트다(없으면 null).
 */
data class ImprovementInput(
    val kind: RunKind,
    val fatigueSignals: List<FatigueSignal>,
    val fatigue: FatigueEvaluation?,
    val splitPaceVariation: SplitPaceVariationResult?,
    val inRange: InRangeRatio?,
    val rules: ReportRules,
    val improvementHint: ImprovementHint? = null,
)

/** 다음에 고칠 점 하나를 고른다(FR-017, SC-003). 항상 정확히 하나를 돌려준다. */
fun interface ImprovementSelector {
    fun select(input: ImprovementInput): Improvement

    companion object {
        const val NONE_PHRASE_KEY = "report.fix.none"

        /**
         * 피로 고칠 점의 phraseKey. 화면 문구는 008 `ImprovementHint.text`를 그대로 쓰고,
         * 저장값(001 `Report.improvement`)에는 이 키와 008 숫자·시작 분을 남긴다.
         */
        const val FATIGUE_PHRASE_KEY = "report.fix.fatigue"

        /** research 9절 우선순위 선택기. 판정 엔진의 기본값이다. */
        val Default: ImprovementSelector = PriorityImprovementSelector
    }
}

/**
 * FR-017 우선순위(research 9절):
 * 1. 008 [ImprovementHint]가 있으면 `FATIGUE`. 숫자는 008 값에 `startedMinute`를 더한다(FR-018).
 * 2. 변동계수 ≥ `largeVariationCv`(0.08)면 `VARIATION`, 숫자 `splitPaceCv`.
 * 3. 범위 밖 시간(빠름 + 느림) ≥ 판정 시간 × `outOfRangeFixRatio`(0.10)면 빠름·느림 중 긴 쪽. 같으면 빠름. 숫자는 그쪽 시간 비율.
 *    깊이 가드로 실패했으면([InRangeRatio.collapsed]) 시간 비율과 상관없이 느림이다.
 * 4. 그 외 `NONE`(`report.fix.none`, "지금처럼 달려요").
 */
object PriorityImprovementSelector : ImprovementSelector {
    // 시간 비율 나눗셈의 부동소수 오차만 받아 준다.
    private const val RATIO_TOLERANCE = 1e-9

    override fun select(input: ImprovementInput): Improvement =
        fatigue(input.improvementHint)
            ?: variation(input)
            ?: outOfRange(input)
            ?: Improvement(ImprovementKind.NONE, ImprovementSelector.NONE_PHRASE_KEY, emptyMap())

    private fun fatigue(hint: ImprovementHint?): Improvement? {
        hint ?: return null
        return Improvement(
            ImprovementKind.FATIGUE,
            ImprovementSelector.FATIGUE_PHRASE_KEY,
            hint.numbers + (STARTED_MINUTE to hint.startedMinute.toDouble()),
        )
    }

    private fun variation(input: ImprovementInput): Improvement? {
        val variation = input.splitPaceVariation ?: return null
        if (variation.cv < input.rules.largeVariationCv - RATIO_TOLERANCE) return null
        return Improvement(ImprovementKind.VARIATION, ReportPhrases.FIX_VARIATION, mapOf(SPLIT_PACE_CV to variation.cv))
    }

    private fun outOfRange(input: ImprovementInput): Improvement? {
        val inRange = input.inRange ?: return null
        if (inRange.judgedMs <= 0) return null
        val judged = inRange.judgedMs.toDouble()
        val outRatio = (inRange.fastOutMs + inRange.slowOutMs) / judged
        if (!inRange.collapsed && outRatio < input.rules.outOfRangeFixRatio - RATIO_TOLERANCE) return null
        return if (!inRange.collapsed && inRange.fastOutMs >= inRange.slowOutMs) {
            Improvement(ImprovementKind.FAST, ReportPhrases.FIX_FAST, mapOf(FAST_OUT_RATIO to inRange.fastOutMs / judged))
        } else {
            Improvement(ImprovementKind.SLOW, ReportPhrases.FIX_SLOW, mapOf(SLOW_OUT_RATIO to inRange.slowOutMs / judged))
        }
    }

    const val STARTED_MINUTE = "startedMinute"
    const val SPLIT_PACE_CV = "splitPaceCv"
    const val FAST_OUT_RATIO = "fastOutRatio"
    const val SLOW_OUT_RATIO = "slowOutRatio"
}
