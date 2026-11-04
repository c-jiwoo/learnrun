package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.report.MinutePace
import com.learnrun.core.domain.report.MinutePaceSeries
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.gap.FinalGapResolver

/**
 * 판정 그래프(spec FR-041, T109). 판정과 같은 1분 창·이동 평균으로 "왜 이런 판정이 나왔는지"를 보여 준다.
 * x는 이동 시간(분)이라 일시정지는 빠진다. 저장 값이 아니라 기록 경로에서 매번 다시 그리지만, 판정과 같은 규칙과 GAP 거리를 쓰므로
 * 같은 기록이면 같은 그림이다. 확정된 판정 값은 바꾸지 않는다.
 *
 * @property points 창마다 판정에 쓴 이동 평균 페이스. [Point.judged]가 false면 출발 구간이라 판정에서 뺀 창이다.
 *   이동 시간이 [MIN_POINT_MS]보다 짧은 창(러닝 끝 몇 초 등)은 페이스가 크게 튀어 점에서 뺀다. 판정 값에는 그대로 들어간다.
 * @property smoothingMinutes 선의 이동 평균 길이(분). 새 규칙은 3, 옛 규칙 기록은 1이다. 범례 이름에 쓴다.
 * @property startExcludedUntilMinute 출발 구간이 끝나는 이동 시간(분). 빼지 않았으면 null.
 * @property collapseLimitSecPerKm 깊이 가드 경계. 5분 평균이 이보다 느려지면 실패다.
 * @property trend 판정 구간 추세선. 판정 구간이 [MIN_TREND_WINDOWS]분보다 짧으면 null.
 * @property collapsed 깊이 가드에 걸렸는지. 판정 결과와 같다.
 */
data class PaceJudgementChart(
    val points: List<Point>,
    val smoothingMinutes: Int,
    val fastSecPerKm: Double,
    val slowSecPerKm: Double,
    val slowLimitSecPerKm: Double,
    val collapseLimitSecPerKm: Double,
    val startExcludedUntilMinute: Double?,
    val trend: Trend?,
    val collapsed: Boolean,
) {
    data class Point(
        val minute: Double,
        val paceSecPerKm: Double,
        val judged: Boolean,
    )

    /**
     * 판정 구간 속도에 맞춘 직선(Theil–Sen, 튀는 창에 덜 끌린다)의 시작·끝 페이스.
     * [slowdownRatio]는 끝 속도가 시작보다 느려진 비율이다. 0.06이면 6% 느려졌고, 음수면 빨라졌다.
     */
    data class Trend(
        val startMinute: Double,
        val startPaceSecPerKm: Double,
        val endMinute: Double,
        val endPaceSecPerKm: Double,
    ) {
        val slowdownRatio: Double get() = 1 - startPaceSecPerKm / endPaceSecPerKm
    }

    companion object {
        /** 그래프를 그리는 최소 창 수. 이보다 짧은 기록은 선 하나로 흐름을 말하기 어렵다. */
        const val MIN_WINDOWS = 3

        /** 추세선을 그리는 최소 판정 창 수(분). */
        const val MIN_TREND_WINDOWS = 10

        /** 그래프 점으로 그리는 창의 최소 이동 시간. 이보다 짧은 창은 GPS 몇 점으로 페이스를 내서 크게 튄다. */
        const val MIN_POINT_MS = 30_000L
    }
}

object PaceJudgementChartBuilder {
    /**
     * 판정 엔진과 같은 경로(목표 달성 시각까지)·GAP 거리·판정 창 규칙으로 그래프를 만든다.
     * 첫 측정·인터벌·목표 페이스 없음·창이 [PaceJudgementChart.MIN_WINDOWS]개보다 적으면 null이다.
     * [ruleVersion]이 [WINDOW_RULES_SINCE]보다 오래된 기록은 그때 판정처럼 1분 창 그대로([JudgementWindowRules.RAW]) 그린다.
     */
    fun build(
        start: RunStartSnapshot,
        tracking: Tracking,
        elevation: ElevationProfile?,
        rules: ReportRules = ReportRules(),
        kind: RunKind = ReportJudgementEngine.kindOf(start, tracking),
        ruleVersion: String? = rules.version,
    ): PaceJudgementChart? {
        val target = start.targetPace ?: return null
        if (kind == RunKind.ASSESSMENT || kind == RunKind.INTERVAL) return null
        val gap = FinalGapResolver.resolve(tracking, elevation)
        val (route, gapDistances) = judgedRoute(tracking, gap.pointGapDistances)
        val windows = MinutePaceSeries.build(route, tracking.pauses, tracking.segments, gapDistances)
        val windowRules = if (usesWindowRules(ruleVersion)) rules.judgementWindow else JudgementWindowRules.RAW
        val series = InRangeRatioCalculator.series(windows, windowRules)

        var elapsedMs = 0L
        var excludedUntil: Double? = null
        val placed =
            series
                .map { item ->
                    val mid = (elapsedMs + item.window.movingMs / 2.0) / MS_PER_MINUTE
                    elapsedMs += item.window.movingMs
                    if (!item.judged) excludedUntil = elapsedMs / MS_PER_MINUTE
                    PaceJudgementChart.Point(mid, item.smoothedPaceSecPerKm, item.judged) to item
                }.filter { (_, item) -> item.window.movingMs >= PaceJudgementChart.MIN_POINT_MS }
        if (placed.size < PaceJudgementChart.MIN_WINDOWS) return null
        val points = placed.map { it.first }
        val collapseLimit = InRangeRatioCalculator.collapseLimit(target, windowRules)
        return PaceJudgementChart(
            points = points,
            smoothingMinutes = windowRules.smoothingWindows,
            fastSecPerKm = target.fastSecPerKm,
            slowSecPerKm = target.slowSecPerKm,
            slowLimitSecPerKm = target.slowSecPerKm + windowRules.slowToleranceSecPerKm,
            collapseLimitSecPerKm = collapseLimit,
            startExcludedUntilMinute = excludedUntil,
            trend = trendOf(placed.filter { (_, item) -> item.judged }.map { (point, item) -> point.minute to item.window }),
            collapsed = series.filter { it.judged }.any { it.longSmoothedPaceSecPerKm > collapseLimit },
        )
    }

    /** 판정 창 규칙(처음 3분 제외·3분 평균·깊이 가드)이 들어간 report 규칙 버전. */
    const val WINDOW_RULES_SINCE = "report-1.1.0"

    /** [ruleVersion]이 `report-MAJOR.MINOR.PATCH` 형식이고 [WINDOW_RULES_SINCE] 이상인지. 형식이 다르면 옛 규칙으로 본다. */
    fun usesWindowRules(ruleVersion: String?): Boolean {
        val version = parse(ruleVersion) ?: return false
        val since = parse(WINDOW_RULES_SINCE)!!
        for (i in version.indices) if (version[i] != since[i]) return version[i] > since[i]
        return true
    }

    private fun parse(ruleVersion: String?): List<Int>? =
        ruleVersion
            ?.let { Regex("""report-(\d+)\.(\d+)\.(\d+)""").matchEntire(it) }
            ?.groupValues
            ?.drop(1)
            ?.map(String::toInt)

    // 1분 창 속도(m/s)에 Theil–Sen 직선을 맞춘다. 페이스가 아니라 속도로 맞춰야 느린 쪽 잡음에 덜 휘둘린다.
    private fun trendOf(windows: List<Pair<Double, MinutePace>>): PaceJudgementChart.Trend? {
        if (windows.size < PaceJudgementChart.MIN_TREND_WINDOWS) return null
        val xs = windows.map { it.first }
        val ys = windows.map { (_, w) -> 1_000.0 / w.paceSecPerKm!! }
        val slopes =
            buildList {
                for (i in xs.indices) for (j in i + 1 until xs.size) if (xs[j] != xs[i]) add((ys[j] - ys[i]) / (xs[j] - xs[i]))
            }
        if (slopes.isEmpty()) return null
        val slope = slopes.median()
        val intercept = xs.indices.map { ys[it] - slope * xs[it] }.median()
        val startSpeed = intercept + slope * xs.first()
        val endSpeed = intercept + slope * xs.last()
        if (startSpeed <= 0 || endSpeed <= 0) return null
        return PaceJudgementChart.Trend(xs.first(), 1_000.0 / startSpeed, xs.last(), 1_000.0 / endSpeed)
    }

    private fun List<Double>.median(): Double {
        val sorted = sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    private const val MS_PER_MINUTE = 60_000.0
}
