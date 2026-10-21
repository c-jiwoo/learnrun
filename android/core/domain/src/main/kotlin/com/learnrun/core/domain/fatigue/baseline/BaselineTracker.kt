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
        if (window.startMovingMs >= fromMs && window.endMovingMs <= toMs) windows += window
        if (window.endMovingMs >= toMs) baseline = build()
        return baseline
    }

    fun reset() {
        windows.clear()
        baseline = null
    }

    private fun build(): Baseline? {
        val paced = windows.filter { it.judgedPaceSecPerKm != null }
        if (paced.isEmpty()) return null
        val paces = paced.map { it.judgedPaceSecPerKm!! }
        val cadences = windows.mapNotNull { it.cadenceSpm }
        return Baseline(
            cadenceSpm = cadences.takeIf { it.isNotEmpty() }?.average(),
            paceSecPerKm = paces.average(),
            paceRangeSecPerKm = paces.max() - paces.min(),
            gapAvailable = paced.all { it.gapPaceSecPerKm != null },
            windowCount = paced.size,
        )
    }
}
