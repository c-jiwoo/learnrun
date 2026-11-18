package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.report.MinutePaceSeries
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.gap.FinalGapResolver
import java.time.Instant

/**
 * 판정 그래프(spec FR-041, T109). 판정과 같은 1분 창·이동 평균으로 "왜 이런 판정이 나왔는지"를 보여 준다.
 * x는 이동 시간(분)이라 일시정지는 빠진다. 저장 값이 아니라 기록 경로에서 매번 다시 그리지만, 판정과 같은 규칙과 GAP 거리를 쓰므로
 * 같은 기록이면 같은 그림이다. 확정된 판정 값은 바꾸지 않는다.
 *
 * @property points 창마다 판정에 쓴 이동 평균 페이스. [Point.judged]가 false면 출발 구간이라 판정에서 뺀 창이다.
 *   [Point.longPaceSecPerKm]은 깊이 가드에 쓴 긴 이동 평균(5분)이다.
 *   이동 시간이 [MIN_POINT_MS]보다 짧은 창(러닝 끝 몇 초 등)은 페이스가 크게 튀어 점에서 뺀다. 판정 값에는 그대로 들어간다.
 * @property smoothingMinutes 선의 이동 평균 길이(분). 새 규칙은 3, 옛 규칙 기록은 1이다. 범례 이름에 쓴다.
 * @property startExcludedUntilMinute 출발 구간이 끝나는 이동 시간(분). 빼지 않았으면 null.
 * @property collapseLimitSecPerKm 깊이 가드 경계. 5분 평균이 이보다 느려지면 실패다.
 * @property collapsed 깊이 가드에 걸렸는지. 판정 결과와 같다.
 * @property collapseStartMinute 판정 구간에서 5분 평균이 [collapseLimitSecPerKm]을 처음 넘은 창의 이동 시간(분). 넘지 않았으면 null.
 * @property spans 판정 창마다 실제 시각 범위와 목표 범위 대비 상태. 경로 지도가 같은 기준으로 선 색을 칠한다.
 *   [points]와 달리 짧은 창도 판정에 들어가므로 뺀 창 없이 모두 담는다.
 */
data class PaceJudgementChart(
    val points: List<Point>,
    val smoothingMinutes: Int,
    val fastSecPerKm: Double,
    val slowSecPerKm: Double,
    val slowLimitSecPerKm: Double,
    val collapseLimitSecPerKm: Double,
    val startExcludedUntilMinute: Double?,
    val collapsed: Boolean,
    val collapseStartMinute: Double? = null,
    val spans: List<Span> = emptyList(),
) {
    /** [startAt]부터 [endAt]까지 달린 판정 창 하나. [tone]이 null이면 출발 구간이라 판정에서 뺀 창이다. */
    data class Span(
        val startAt: Instant,
        val endAt: Instant,
        val tone: PaceTone?,
    )

    /** [at]이 들어 있는 창의 상태. 어느 창에도 없거나(일시정지 등) 판정에서 뺀 창이면 null이다. */
    fun toneAt(at: Instant): PaceTone? {
        var low = 0
        var high = spans.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val span = spans[mid]
            when {
                at.isBefore(span.startAt) -> high = mid - 1
                at.isAfter(span.endAt) -> low = mid + 1
                else -> return span.tone
            }
        }
        return null
    }

    data class Point(
        val minute: Double,
        val paceSecPerKm: Double,
        val judged: Boolean,
        val longPaceSecPerKm: Double? = null,
    )

    companion object {
        /** 그래프를 그리는 최소 창 수. 이보다 짧은 기록은 선 하나로 흐름을 말하기 어렵다. */
        const val MIN_WINDOWS = 3

        /** 그래프 점으로 그리는 창의 최소 이동 시간. 이보다 짧은 창은 GPS 몇 점으로 페이스를 내서 크게 튄다. */
        const val MIN_POINT_MS = 30_000L
    }
}

object PaceJudgementChartBuilder {
    /**
     * 판정 엔진과 같은 경로(목표 달성 시각까지)·GAP 거리·판정 창 규칙으로 그래프를 만든다.
     * 첫 측정·목표 페이스 없음·창이 [PaceJudgementChart.MIN_WINDOWS]개보다 적으면 null이다.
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
        if (kind == RunKind.ASSESSMENT) return null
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
                    PaceJudgementChart.Point(mid, item.smoothedPaceSecPerKm, item.judged, item.longSmoothedPaceSecPerKm) to item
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
            collapsed = series.filter { it.judged }.any { it.longSmoothedPaceSecPerKm > collapseLimit },
            collapseStartMinute =
                placed
                    .firstOrNull { (_, item) ->
                        item.judged && item.longSmoothedPaceSecPerKm > collapseLimit
                    }?.first
                    ?.minute,
            spans =
                series.map {
                    PaceJudgementChart.Span(
                        it.window.startAt,
                        it.window.endAt,
                        InRangeRatioCalculator.tone(it, target, windowRules),
                    )
                },
        )
    }

    /**
     * 목표 페이스가 없는 실력 측정의 페이스 흐름(009 US7). 판정과 같은 1분 창·3분 이동 평균 선만 만들고 판정·목표 범위는 없다.
     * 경사 보정 없이 실제 거리로 계산한다. 창이 [PaceJudgementChart.MIN_WINDOWS]개보다 적으면 null이다.
     */
    fun averageLine(
        tracking: Tracking,
        rules: ReportRules = ReportRules(),
    ): List<PaceJudgementChart.Point>? {
        val windows = MinutePaceSeries.build(tracking.routePoints, tracking.pauses, tracking.segments, null)
        val windowRules = rules.judgementWindow
        var elapsedMs = 0L
        val points =
            InRangeRatioCalculator
                .series(windows, windowRules.copy(startExcludeMs = 0))
                .mapNotNull { item ->
                    val mid = (elapsedMs + item.window.movingMs / 2.0) / MS_PER_MINUTE
                    elapsedMs += item.window.movingMs
                    if (item.window.movingMs < PaceJudgementChart.MIN_POINT_MS) return@mapNotNull null
                    PaceJudgementChart.Point(mid, item.smoothedPaceSecPerKm, judged = true)
                }
        return points.takeIf { it.size >= PaceJudgementChart.MIN_WINDOWS }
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

    private const val MS_PER_MINUTE = 60_000.0
}
