package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.DetectorResult
import com.learnrun.core.domain.fatigue.EngineTick
import com.learnrun.core.domain.fatigue.FatigueDetector
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.model.run.FatigueSignalKind

/** 피로 신호 원인 코드(data-model 1절). 원인끼리 정렬할 때 이 순서를 쓴다. */
object FatigueCauses {
    const val CADENCE_DROP = "CADENCE_DROP"
    const val PACE_SLOWDOWN = "PACE_SLOWDOWN"
    const val PACE_UNSTABLE = "PACE_UNSTABLE"
    const val HR_OVER_LIMIT = "HR_OVER_LIMIT"
    const val HR_DRIFT = "HR_DRIFT"

    val ORDER = listOf(CADENCE_DROP, PACE_SLOWDOWN, PACE_UNSTABLE, HR_OVER_LIMIT, HR_DRIFT)

    fun sorted(causes: Collection<String>): List<String> = causes.distinct().sortedBy { ORDER.indexOf(it) }
}

/**
 * 케이던스 하락·페이스 저하(FR-005, FR-009, research 6절). 이번 1분 창을 초반 기준과 비교한다.
 *
 * - 케이던스 ≤ 기준 × (1 − [FatigueRuleSet.cadenceDropRatio]) **그리고** 페이스 ≥ 기준 × (1 + [FatigueRuleSet.paceSlowdownRatio]).
 * - 이번 창에 케이던스가 없거나(1분 무샘플·권한 거절) 기준 케이던스가 없으면 페이스 조건만 보고 원인에 `CADENCE_DROP`을 넣지 않는다.
 * - GAP이 없는 창은 원 페이스로 보고 지속 시간을 2배로 늘린다(research 5절).
 */
class CadenceDropDetector(
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
) : FatigueDetector {
    override val kind = FatigueSignalKind.FATIGUE

    override fun evaluate(tick: EngineTick): DetectorResult? {
        val window = tick.window
        val baseline = tick.baseline
        val pace = window.judgedPaceSecPerKm ?: return null
        val gapAvailable = window.gapPaceSecPerKm != null && baseline.gapAvailable
        val paceRatio = pace / baseline.paceSecPerKm
        val slowed = paceRatio >= 1 + rules.paceSlowdownRatio - EPSILON
        val baselineCadence = baseline.cadenceSpm
        val cadence = window.cadenceSpm
        val cadenceRatio = if (baselineCadence != null && cadence != null) cadence / baselineCadence else null
        val condition = if (cadenceRatio == null) slowed else slowed && cadenceRatio <= 1 - rules.cadenceDropRatio + EPSILON
        val evidence =
            buildMap {
                if (cadenceRatio != null) {
                    put("baselineCadenceSpm", baselineCadence!!)
                    put("cadenceAtDetectSpm", cadence!!)
                    put("cadenceRatio", cadenceRatio)
                }
                put("baselineGapPaceSecPerKm", baseline.paceSecPerKm)
                put("gapPaceAtDetectSecPerKm", pace)
                put("paceRatio", paceRatio)
                put("gapAvailable", if (gapAvailable) 1.0 else 0.0)
            }
        return DetectorResult(
            condition = condition,
            requiredMs = PersistenceGate.fatigueRequiredMs(rules, tick.context.sensitive, gapAvailable),
            causes =
                if (cadenceRatio ==
                    null
                ) {
                    listOf(FatigueCauses.PACE_SLOWDOWN)
                } else {
                    listOf(FatigueCauses.CADENCE_DROP, FatigueCauses.PACE_SLOWDOWN)
                },
            evidence = evidence,
        )
    }

    private companion object {
        // 기준과 같은 비율(5%·10%)도 조건에 넣는다. 나눗셈 오차로 경계가 빠지지 않게 한다.
        const val EPSILON = 1e-9
    }
}
