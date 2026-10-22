package com.learnrun.core.domain.report.calorie

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.StartWeight
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.port.CalorieEstimator

/** MET 표 한 점. [speedKmh]에서 [met]이다. */
data class MetPoint(
    val speedKmh: Double,
    val met: Double,
)

/**
 * MET 칼로리 규칙(research 8·13절 초안 값). P2 `ReportRuleSet`이 생기면 그 값으로 만든다.
 * 표는 Compendium of Physical Activities 2011 걷기·달리기 값이고 속도는 mph를 km/h로 바꿔 소수 첫째 자리로 반올림했다.
 * 2024 개정판과 대조는 후속 확인 항목이다.
 */
data class MetCalorieRules(
    val version: String = MetCalorieEstimator.MET_VERSION,
    /** 이 속도 미만은 걷기 표, 이상은 달리기 표다. */
    val runningFromKmh: Double = 6.4,
    val walking: List<MetPoint> = WALKING_2011,
    val running: List<MetPoint> = RUNNING_2011,
    /** 체중이 없을 때 쓰는 001 시작 조건 기본 체중. */
    val defaultWeightKg: Double = 65.0,
) {
    companion object {
        val WALKING_2011 =
            listOf(
                MetPoint(3.2, 2.8),
                MetPoint(4.0, 3.0),
                MetPoint(4.8, 3.5),
                MetPoint(5.6, 4.3),
                MetPoint(6.4, 5.0),
            )
        val RUNNING_2011 =
            listOf(
                MetPoint(6.4, 6.0),
                MetPoint(8.0, 8.3),
                MetPoint(8.4, 9.0),
                MetPoint(9.7, 9.8),
                MetPoint(10.8, 10.5),
                MetPoint(11.3, 11.0),
                MetPoint(12.1, 11.5),
                MetPoint(12.9, 11.8),
                MetPoint(13.8, 12.3),
                MetPoint(14.5, 12.8),
                MetPoint(16.1, 14.5),
                MetPoint(17.7, 16.0),
                MetPoint(19.3, 19.0),
                MetPoint(20.9, 19.8),
                MetPoint(22.5, 23.0),
            )
    }
}

/**
 * 001 [CalorieEstimator]의 MET 구현(research 8절, FR-010). 009 종료 처리와 011이 같이 쓴다.
 * 평균 이동 속도(거리 ÷ 이동 시간, GAP 아님)로 MET를 고르고 `kcal = MET × 시작 당시 체중(kg) × 이동 시간(h)`이다.
 * 이동 시간이 0이거나 페이스가 없거나 모르는 MET 버전이면 null이다.
 */
class MetCalorieEstimator(
    private val clock: Clock,
    private val rules: MetCalorieRules = MetCalorieRules(),
) : CalorieEstimator {
    override fun estimate(
        startWeight: StartWeight,
        movingMs: Long,
        pace: Double?,
        metVersion: String,
    ): CalorieEstimate? {
        if (metVersion != rules.version || movingMs <= 0 || pace == null || pace <= 0) return null
        val known = startWeight.weightKg > 0
        val weightKg = if (known) startWeight.weightKg else rules.defaultWeightKg
        val met = metFor(SECONDS_PER_HOUR / pace)
        return CalorieEstimate(
            runId = startWeight.runId,
            weightKg = weightKg,
            weightSource = if (known) startWeight.weightSource else WeightSource.DEFAULT,
            movingMs = movingMs,
            paceSecPerKm = pace,
            metVersion = rules.version,
            caloriesKcal = met * weightKg * movingMs / MS_PER_HOUR,
            calculatedAt = clock.now(),
        )
    }

    /** 속도(km/h)의 MET. 표 사이는 선형 보간하고 표 양 끝 밖은 끝 값으로 고정한다. */
    fun metFor(speedKmh: Double): Double = interpolate(if (speedKmh < rules.runningFromKmh) rules.walking else rules.running, speedKmh)

    private fun interpolate(
        table: List<MetPoint>,
        speedKmh: Double,
    ): Double {
        if (speedKmh <= table.first().speedKmh) return table.first().met
        if (speedKmh >= table.last().speedKmh) return table.last().met
        val upper = table.indexOfFirst { it.speedKmh >= speedKmh }
        val a = table[upper - 1]
        val b = table[upper]
        return a.met + (b.met - a.met) * (speedKmh - a.speedKmh) / (b.speedKmh - a.speedKmh)
    }

    companion object {
        const val MET_VERSION = "met-1.0.0"
        private const val SECONDS_PER_HOUR = 3_600.0
        private const val MS_PER_HOUR = 3_600_000.0
    }
}
