package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.report.MinutePace
import com.learnrun.core.domain.report.MinutePaceSeries
import kotlin.math.floor

/**
 * 범위 안 시간 비율과 그 분자·분모(data-model 1절 `ReportDetail`). [ratio]는 0~1 원값이고 판정 창 시간이 0이면 null이다.
 * [fastOutMs]·[slowOutMs]는 범위보다 빠른·느린 창 시간으로 고칠 점 선택에 쓴다.
 */
data class InRangeRatio(
    val ratio: Double?,
    val inRangeMs: Long,
    val judgedMs: Long,
    val fastOutMs: Long,
    val slowOutMs: Long,
) {
    /** 화면 "목표 페이스로 달린 시간 N%"의 N. 내림 정수다. */
    val displayPercent: Int? get() = ratio?.let(InRangeRatioCalculator::displayPercent)
}

/**
 * 범위 안 시간 비율(research 2절, FR-001). [MinutePaceSeries] 1분 창마다 GAP 페이스(없으면 원 페이스)가
 * `fast ≤ pace ≤ slow`이면 그 창 이동 시간을 범위 안으로 센다. 비율 = 범위 안 창 시간 합 ÷ 판정 창 시간 합.
 * 거리를 알 수 없는 창(페이스 null)은 분자·분모 모두에서 뺀다.
 */
object InRangeRatioCalculator {
    // 창 페이스는 이동 시간 ÷ 거리라 경계 값에서 부동소수 오차가 난다. 그만큼만 경계를 넓힌다(초/km).
    private const val BOUNDARY_TOLERANCE = 1e-9

    // 0.29 × 100 = 28.999…처럼 표현 오차로 한 단계 내려가지 않게 더하는 값.
    private const val PERCENT_TOLERANCE = 1e-9

    fun calculate(
        windows: List<MinutePace>,
        targetPace: PaceRange,
    ): InRangeRatio {
        var inRange = 0L
        var judged = 0L
        var fast = 0L
        var slow = 0L
        for (window in windows) {
            val pace = window.paceSecPerKm ?: continue
            judged += window.movingMs
            when {
                pace < targetPace.fastSecPerKm - BOUNDARY_TOLERANCE -> fast += window.movingMs
                pace > targetPace.slowSecPerKm + BOUNDARY_TOLERANCE -> slow += window.movingMs
                else -> inRange += window.movingMs
            }
        }
        val ratio = if (judged > 0) inRange.toDouble() / judged else null
        return InRangeRatio(ratio, inRange, judged, fast, slow)
    }

    /** 경로에서 1분 창을 만들어 바로 계산한다. [gapDistances]는 [MinutePaceSeries.build]와 같다. */
    fun calculate(
        route: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        gapDistances: List<Double?>?,
        targetPace: PaceRange,
    ): InRangeRatio = calculate(MinutePaceSeries.build(route, pauses, segments, gapDistances), targetPace)

    /** 0~1 비율의 화면 백분율. 69.6%를 "70%"로 올려 보이지 않게 내림한다(research 2절). */
    fun displayPercent(ratio: Double): Int = floor(ratio * 100 + PERCENT_TOLERANCE).toInt()
}
