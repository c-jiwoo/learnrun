package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.DetectorResult
import com.learnrun.core.domain.fatigue.EngineTick
import com.learnrun.core.domain.fatigue.FatigueDetector
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.report.MinutePaceSeries
import kotlin.math.abs
import kotlin.math.sign

/**
 * 페이스 흔들림(FR-006, research 6절). 최근 [FatigueRuleSet.instabilityWindowMs](1분 창 3개) 페이스의 최고 − 최저가
 * 초반 기준 변동 폭 × [FatigueRuleSet.instabilityRangeMultiplier] 이상이고, 창 사이 두 변화가 모두 바닥값보다 크며 방향이 반대일 때 참이다.
 * 한 방향으로만 바뀐 3분은 페이스 저하라 여기서 보지 않는다. 기준 변동 폭은 [FatigueRuleSet.instabilityBaselineFloorSecPerKm]보다 작게 보지 않는다.
 */
class PaceInstabilityDetector(
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
) : FatigueDetector {
    override val kind = FatigueSignalKind.FATIGUE

    private val count = (rules.instabilityWindowMs / MinutePaceSeries.WINDOW_MS).toInt()

    override fun evaluate(tick: EngineTick): DetectorResult? {
        val recent = tick.recentWindows.takeLast(count)
        if (recent.size < count || recent.last() != tick.window) return null
        val paces = recent.map { it.judgedPaceSecPerKm ?: return null }
        val floor = rules.instabilityBaselineFloorSecPerKm
        val baselineRange = maxOf(tick.baseline.paceRangeSecPerKm, floor)
        val range = paces.max() - paces.min()
        val rangeRatio = range / baselineRange
        val moves = paces.zipWithNext { a, b -> b - a }
        val backAndForth = moves.zipWithNext().any { (a, b) -> abs(a) > floor && abs(b) > floor && sign(a) != sign(b) }
        val gapAvailable = recent.all { it.gapPaceSecPerKm != null } && tick.baseline.gapAvailable
        return DetectorResult(
            condition = backAndForth && rangeRatio >= rules.instabilityRangeMultiplier - EPSILON,
            requiredMs = PersistenceGate.fatigueRequiredMs(rules, tick.context.sensitive, gapAvailable),
            causes = listOf(FatigueCauses.PACE_UNSTABLE),
            evidence =
                mapOf(
                    "baselinePaceRangeSecPerKm" to baselineRange,
                    "recentPaceRangeSecPerKm" to range,
                    "rangeRatio" to rangeRatio,
                ),
        )
    }

    private companion object {
        // 기준의 2배와 같은 폭도 조건에 넣는다.
        const val EPSILON = 1e-9
    }
}
