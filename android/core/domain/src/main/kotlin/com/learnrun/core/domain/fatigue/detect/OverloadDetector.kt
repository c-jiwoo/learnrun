package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.DetectorResult
import com.learnrun.core.domain.fatigue.EngineTick
import com.learnrun.core.domain.fatigue.FatigueContext
import com.learnrun.core.domain.fatigue.FatigueDetector
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.MinuteMetric
import com.learnrun.core.domain.model.run.FatigueSignalKind
import java.time.ZoneOffset
import kotlin.math.roundToInt

/** 심박은 페이스·케이던스 기준과 독립적으로 본다. 공백 창을 사이에 두고 지속 시간을 잇지 않는다. */
class OverloadDetector(
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
) : FatigueDetector {
    override val kind = FatigueSignalKind.OVERLOAD

    override fun evaluate(tick: EngineTick): DetectorResult? {
        val window = tick.window
        if (!valid(window) && !window.heartRateIrregular) return null
        val limit = limitBpm(tick.context, rules)
        val recent = tick.recentWindows.takeLastWhile { valid(it) && it.heartRateBpm!! > limit }
        var cursor = window.endMovingMs
        var overloadMs = 0L
        for (item in recent.asReversed()) {
            if (item.endMovingMs != cursor) break
            overloadMs += item.endMovingMs - item.startMovingMs
            cursor = item.startMovingMs
        }
        val stop = window.heartRateIrregular || overloadMs >= rules.stopAdviceOverloadMs
        return DetectorResult(
            condition = (window.heartRateBpm?.let { it > limit } == true) || window.heartRateIrregular,
            requiredMs =
                if (window.heartRateIrregular) {
                    0
                } else if (tick.context.sensitive) {
                    rules.sensitivePersistMs
                } else {
                    rules.overloadPersistMs
                },
            causes = listOf(FatigueCauses.HR_OVER_LIMIT),
            evidence =
                buildMap {
                    put("hrLimitBpm", limit.toDouble())
                    window.heartRateBpm?.let { put("hrAtDetectBpm", it) }
                    put("overloadMs", overloadMs.toDouble())
                    put("stopAdvice", if (stop) 1.0 else 0.0)
                },
        )
    }

    private fun valid(window: MinuteMetric) =
        window.heartRateBpm != null &&
            window.heartRateSampleCount >= rules.hrMinSamplesPerMinute && window.heartRateGapMs < rules.hrGapMs

    companion object {
        fun limitBpm(
            context: FatigueContext,
            rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
        ): Int {
            val birthYear = context.birthYear ?: return rules.hrLimitDefaultBpm
            val age = context.startedAt.atZone(ZoneOffset.UTC).year - birthYear
            return ((220 - age) * rules.hrLimitFactor).roundToInt()
        }
    }
}
