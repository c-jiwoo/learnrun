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
 * [fastOutMs]·[slowOutMs]는 범위보다 빠른·느린 창 시간으로 고칠 점 선택에 쓴다. 빠른 쪽은 판정에 쓰지 않아서
 * [fastOutMs]는 [inRangeMs]에도 들어 있다. 빠른 시간은 깊이 가드와 같은 긴 이동 평균이 빠른 쪽 경계보다
 * [JudgementWindowRules.fastHintMarginSecPerKm]만큼 더 빠를 때만 센다.
 * 범위 안을 고르게 달린 러닝이 GPS 잡음 때문에 "빨랐어요" 고칠 점을 받지 않게 하기 위해서다.
 * [slowestPaceSecPerKm]는 깊이 가드가 본 가장 느린 이동 평균 페이스이고, [collapsed]면 비율과 상관없이 실패다(FR-003).
 */
data class InRangeRatio(
    val ratio: Double?,
    val inRangeMs: Long,
    val judgedMs: Long,
    val fastOutMs: Long,
    val slowOutMs: Long,
    val slowestPaceSecPerKm: Double? = null,
    val collapsed: Boolean = false,
) {
    /** 화면 "목표 페이스를 지킨 시간 N%"의 N. 내림 정수다. */
    val displayPercent: Int? get() = ratio?.let(InRangeRatioCalculator::displayPercent)
}

/**
 * 판정 창 하나와 판정에 쓰는 이동 평균 페이스(초/km). [judged]가 false면 출발 구간이라 판정에서 뺀 창이다.
 * [smoothedPaceSecPerKm]는 범위 안을 셀 때, [longSmoothedPaceSecPerKm]는 깊이 가드와 '빨랐어요' 고칠 점에 쓴다.
 */
data class JudgedWindow(
    val window: MinutePace,
    val judged: Boolean,
    val smoothedPaceSecPerKm: Double,
    val longSmoothedPaceSecPerKm: Double,
)

/**
 * 판정 창 규칙(spec FR-001·FR-003, 2026-11-04 변경). 값의 원본은 `shared/rules/report-rules.json`이다.
 *
 * @property startExcludeMs 처음 이 이동 시간은 출발 구간으로 보고 판정에서 뺀다.
 * @property smoothingWindows 범위 안을 셀 때 쓰는 이동 평균 창 수(가운데 기준, 홀수).
 * @property slowToleranceSecPerKm 느린 쪽 경계에서 이만큼 느려도 범위 안으로 센다.
 * @property collapseWindows 깊이 가드가 보는 이동 평균 창 수(홀수).
 * @property collapseMarginSecPerKm 깊이 가드 이동 평균이 느린 쪽 경계보다 이만큼 넘게 느리면 실패다.
 * @property fastHintMarginSecPerKm 고칠 점용 빠른 시간은 깊이 가드와 같은 이동 평균이 빠른 쪽 경계보다 이만큼 더 빠를 때만 센다.
 */
data class JudgementWindowRules(
    val startExcludeMs: Long,
    val smoothingWindows: Int,
    val slowToleranceSecPerKm: Double,
    val collapseWindows: Int,
    val collapseMarginSecPerKm: Double,
    val fastHintMarginSecPerKm: Double,
) {
    init {
        require(startExcludeMs >= 0) { "startExcludeMs는 0 이상이다: $startExcludeMs" }
        require(smoothingWindows >= 1 && smoothingWindows % 2 == 1) { "smoothingWindows는 1 이상 홀수다: $smoothingWindows" }
        require(collapseWindows >= 1 && collapseWindows % 2 == 1) { "collapseWindows는 1 이상 홀수다: $collapseWindows" }
    }

    companion object {
        /** 제외·평활·여유·가드 없이 1분 창을 그대로 센다. 계산 경계를 따로 보는 테스트용이다. */
        val RAW =
            JudgementWindowRules(
                startExcludeMs = 0,
                smoothingWindows = 1,
                slowToleranceSecPerKm = 0.0,
                collapseWindows = 1,
                collapseMarginSecPerKm = Double.POSITIVE_INFINITY,
                fastHintMarginSecPerKm = 0.0,
            )
    }
}

/**
 * 범위 안 시간 비율(research 2절, spec FR-001·FR-003). [MinutePaceSeries] 1분 창으로 계산한다.
 *
 * 1. 이동 시간 앞 [JudgementWindowRules.startExcludeMs]에 끝나는 창은 뺀다. 짧은 목표 러닝도 빼고, 남는 창이 없으면 비율은 null이다(009 FR-006).
 * 2. 창마다 앞뒤 창을 합친 이동 평균 페이스(이동 시간 합 ÷ 거리 합)를 구한다. GPS 1분 오차가 범위 반폭보다 커서
 *    1분 창 그대로 세면 경계 근처에서 고르게 달린 러닝도 떨어진다.
 * 3. 평균 페이스가 `slow + 여유` 이하이면 그 창 이동 시간을 범위 안으로 센다. 빠른 쪽 경계는 판정에 쓰지 않는다.
 *    고칠 점용 빠른 시간은 [JudgementWindowRules.collapseWindows] 이동 평균이 `fast - fastHintMargin`보다 빠른 창만 센다.
 * 4. 깊이 가드: 더 긴 이동 평균 페이스가 한 번이라도 `slow + collapseMargin`보다 느리면 [InRangeRatio.collapsed].
 *    비율은 범위 밖에 얼마나 오래 있었는지만 세서, 끝에서 크게 무너진 러닝을 따로 거른다.
 *
 * 거리를 알 수 없는 창(페이스 null)은 분자·분모와 이동 평균 모두에서 뺀다. 이동 평균은 [MinutePaceSeries] 순서의 이웃 창으로 만든다.
 */
object InRangeRatioCalculator {
    // 창 페이스는 이동 시간 ÷ 거리라 경계 값에서 부동소수 오차가 난다. 그만큼만 경계를 넓힌다(초/km).
    private const val BOUNDARY_TOLERANCE = 1e-9

    // 0.29 × 100 = 28.999…처럼 표현 오차로 한 단계 내려가지 않게 더하는 값.
    private const val PERCENT_TOLERANCE = 1e-9

    fun calculate(
        windows: List<MinutePace>,
        targetPace: PaceRange,
        rules: JudgementWindowRules,
    ): InRangeRatio {
        val judged = series(windows, rules).filter { it.judged }
        val fastLimit = fastLimit(targetPace, rules)
        val slowLimit = slowLimit(targetPace, rules)
        var inRange = 0L
        var judgedMs = 0L
        var fast = 0L
        var slow = 0L
        judged.forEach { item ->
            val movingMs = item.window.movingMs
            judgedMs += movingMs
            if (item.smoothedPaceSecPerKm > slowLimit) {
                slow += movingMs
            } else {
                inRange += movingMs
                if (item.longSmoothedPaceSecPerKm < fastLimit) fast += movingMs
            }
        }
        val slowest = judged.maxOfOrNull { it.longSmoothedPaceSecPerKm }
        val collapsed = slowest != null && slowest > collapseLimit(targetPace, rules) + BOUNDARY_TOLERANCE
        val ratio = if (judgedMs > 0) inRange.toDouble() / judgedMs else null
        return InRangeRatio(ratio, inRange, judgedMs, fast, slow, slowest, collapsed)
    }

    /**
     * 거리를 아는 창마다 판정에 쓰는 이동 평균 페이스를 붙인다. 판정 그래프(T109)가 판정과 같은 값을 그리도록 [calculate]도 이 값을 쓴다.
     * 출발 구간 창은 [JudgedWindow.judged]가 false이고, 이동 평균은 출발 구간과 판정 구간을 따로 낸다.
     */
    fun series(
        windows: List<MinutePace>,
        rules: JudgementWindowRules,
    ): List<JudgedWindow> {
        val valid = windows.filter { it.paceSecPerKm != null }
        val judged = withoutStart(valid, rules.startExcludeMs)
        val excluded = valid.take(valid.size - judged.size)
        return excluded.smoothed(rules, judged = false) + judged.smoothed(rules, judged = true)
    }

    /**
     * 판정 창 하나가 목표 범위에 비해 어땠는지. [calculate]와 같은 경계로 센다. 3분 평균이 느린 쪽 경계보다 느리면 [PaceTone.SLOW],
     * 그 밖은 범위 안이고 그중 긴 이동 평균이 빠른 쪽 경계보다 빠르면 [PaceTone.FAST]다. 출발 구간이라 판정에서 뺀 창은 null이다.
     */
    fun tone(
        item: JudgedWindow,
        targetPace: PaceRange,
        rules: JudgementWindowRules,
    ): PaceTone? =
        when {
            !item.judged -> null
            item.smoothedPaceSecPerKm > slowLimit(targetPace, rules) -> PaceTone.SLOW
            item.longSmoothedPaceSecPerKm < fastLimit(targetPace, rules) -> PaceTone.FAST
            else -> PaceTone.IN_RANGE
        }

    private fun fastLimit(
        targetPace: PaceRange,
        rules: JudgementWindowRules,
    ): Double = targetPace.fastSecPerKm - rules.fastHintMarginSecPerKm - BOUNDARY_TOLERANCE

    private fun slowLimit(
        targetPace: PaceRange,
        rules: JudgementWindowRules,
    ): Double = targetPace.slowSecPerKm + rules.slowToleranceSecPerKm + BOUNDARY_TOLERANCE

    /** 깊이 가드 경계(초/km). 5분 이동 평균이 이보다 느리면 실패다. */
    fun collapseLimit(
        targetPace: PaceRange,
        rules: JudgementWindowRules,
    ): Double = targetPace.slowSecPerKm + rules.collapseMarginSecPerKm

    private fun List<MinutePace>.smoothed(
        rules: JudgementWindowRules,
        judged: Boolean,
    ): List<JudgedWindow> {
        val short = movingAveragePaces(this, rules.smoothingWindows)
        val long = movingAveragePaces(this, rules.collapseWindows)
        return mapIndexed { i, window -> JudgedWindow(window, judged, short[i], long[i]) }
    }

    /** 경로에서 1분 창을 만들어 바로 계산한다. [gapDistances]는 [MinutePaceSeries.build]와 같다. */
    fun calculate(
        route: List<RoutePoint>,
        pauses: List<Pause>,
        segments: List<TrackSegment>,
        gapDistances: List<Double?>?,
        targetPace: PaceRange,
        rules: JudgementWindowRules,
    ): InRangeRatio = calculate(MinutePaceSeries.build(route, pauses, segments, gapDistances), targetPace, rules)

    /** 0~1 비율의 화면 백분율. 69.6%를 "70%"로 올려 보이지 않게 내림한다(research 2절). */
    fun displayPercent(ratio: Double): Int = floor(ratio * 100 + PERCENT_TOLERANCE).toInt()

    // 출발 구간을 뺀 창. 항상 원래 목록의 뒷부분이다.
    private fun withoutStart(
        windows: List<MinutePace>,
        excludeMs: Long,
    ): List<MinutePace> {
        if (excludeMs <= 0) return windows
        var elapsed = 0L
        val firstKept =
            windows.indexOfFirst { window ->
                elapsed += window.movingMs
                elapsed > excludeMs
            }
        // 출발 구간보다 짧은 러닝은 판정할 창이 없다. 짧은 목표를 채운 러닝도 첫 3분은 빼고, 남는 시간이 없으면 비율·통과를 비운다(009 FR-001·FR-006, 2026-11-16).
        if (firstKept < 0) return emptyList()
        // 끊김으로 짧아진 창이 출발 구간 끝에 걸치면 그 창도 출발 구간으로 보고 다음 창부터 판정한다.
        val startAt = if (elapsed - windows[firstKept].movingMs >= excludeMs) firstKept else firstKept + 1
        return windows.drop(startAt)
    }

    // 창 i를 가운데에 둔 이동 평균 페이스(초/km). 양 끝은 있는 창만 쓴다. 거리 가중이라 짧은 창에 끌려가지 않는다.
    private fun movingAveragePaces(
        windows: List<MinutePace>,
        size: Int,
    ): List<Double> {
        val half = size / 2
        return windows.indices.map { i ->
            val from = maxOf(0, i - half)
            val to = minOf(windows.lastIndex, i + half)
            var moving = 0L
            var meters = 0.0
            for (j in from..to) {
                moving += windows[j].movingMs
                meters += windows[j].gapDistanceMeters ?: windows[j].distanceMeters
            }
            moving / meters
        }
    }
}

/** 판정 창이 목표 범위에 비해 어땠는지. 범위 안 시간 비율과 같은 경계로 정한다. */
enum class PaceTone {
    SLOW,
    IN_RANGE,
    FAST,
}
