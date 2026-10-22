package com.learnrun.core.domain.fatigue.baseline

import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.MinuteMetric

/** 초반 기준(research 3절). 페이스는 GAP이 없는 창이면 원 페이스다. */
data class Baseline(
    val cadenceSpm: Double?,
    val paceSecPerKm: Double,
    // 기준 창 페이스의 최고 − 최저.
    val paceRangeSecPerKm: Double,
    // 기준 창이 모두 GAP 페이스였으면 true.
    val gapAvailable: Boolean,
    val windowCount: Int,
)

/**
 * 이동 시간 [FatigueRuleSet.warmupExcludeMs]부터 [FatigueRuleSet.baselineWindowMs] 동안의 1분 창(기본 3:00~8:00, 5개)으로
 * 평균 케이던스·평균 페이스·페이스 변동 폭을 잡는다. 그 구간이 끝나기 전(기본 8분 전)에는 기준이 없다.
 * 신호 끊김 등으로 페이스 있는 창이 [FatigueRuleSet.baselineMinWindows]보다 적으면 뒤 창을 차례로 더해 그 수가 찼을 때 잡는다.
 * 한 번 잡은 기준은 달리기가 끝날 때까지 바꾸지 않는다.
 */
class BaselineTracker(
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
) {
    private val windows = mutableListOf<MinuteMetric>()

    private val fromMs get() = rules.warmupExcludeMs
    private val toMs get() = rules.warmupExcludeMs + rules.baselineWindowMs

    var baseline: Baseline? = null
        private set

    /** 1분 창을 이동 시간 순서대로 넣는다. 지금 기준을 돌려준다. */
    fun add(window: MinuteMetric): Baseline? {
        if (baseline != null) return baseline
        if (window.startMovingMs < fromMs) return null
        // 기준 구간 안 창은 모두 모은다. 구간이 끝난 뒤에는 창이 모자랄 때만 뒤 창을 더한다.
        if (window.endMovingMs <= toMs || pacedCount() < rules.baselineMinWindows) windows += window
        if (window.endMovingMs >= toMs && pacedCount() >= rules.baselineMinWindows) baseline = build()
        return baseline
    }

    fun reset() {
        windows.clear()
        baseline = null
    }

    private fun pacedCount(): Int = windows.count { it.judgedPaceSecPerKm != null }

    private fun build(): Baseline {
        val paced = windows.filter { it.judgedPaceSecPerKm != null }
        val paces = paced.map { it.judgedPaceSecPerKm!! }
        val cadences = paced.mapNotNull { it.cadenceSpm }
        return Baseline(
            cadenceSpm = cadences.takeIf { it.isNotEmpty() }?.average(),
            paceSecPerKm = paces.average(),
            paceRangeSecPerKm = paces.max() - paces.min(),
            gapAvailable = paced.all { it.gapPaceSecPerKm != null },
            windowCount = paced.size,
        )
    }
}
