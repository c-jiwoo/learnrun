package com.learnrun.core.domain.tracking.gap

import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.tracking.AltitudeSource
import com.learnrun.core.domain.tracking.LiveGap
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import kotlin.math.pow

/** GAP 계산 입력 한 점. [distanceMeters]는 채택 거리 누적, [altitudeMeters]는 평활한 고도다. */
data class GapPoint(
    val distanceMeters: Double,
    val altitudeMeters: Double,
    val movingMs: Long,
)

/**
 * 006이 소유하는 경사 보정 페이스(GAP) 단일 계산식(research 9절). 달리는 중 [LiveGapWindow], 종료 때 잠정 [splits],
 * 결과 확정 때 009가 DEM 고도로 같은 [splits]를 부른다. 008·009는 식을 따로 두지 않는다.
 *
 * Minetti(2002) 에너지 비용 C(i)=155.4i⁵−30.4i⁴−43.3i³+46.3i²+19.5i+3.6, 등가 평지 속도 = v·C(i)/C(0).
 * 경사는 수평 30m 이상 창에서 고도차로 구하고 ±0.25로 자른다.
 */
object GapCalculator {
    private val flatCost = cost(0.0)

    fun cost(grade: Double): Double =
        155.4 * grade.pow(5) - 30.4 * grade.pow(4) - 43.3 * grade.pow(3) + 46.3 * grade.pow(2) + 19.5 * grade + 3.6

    /** 평지 대비 에너지 비율. 오르막은 1보다 크다. */
    fun factor(
        grade: Double,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): Double = cost(grade.coerceIn(-config.gapGradeLimit, config.gapGradeLimit)) / flatCost

    /** 실제 페이스(초/km)를 평지 등가 페이스로 바꾼다. */
    fun gapPace(
        paceSecPerKm: Double,
        grade: Double,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): Double = paceSecPerKm / factor(grade, config)

    /**
     * 1km 구간별 GAP 페이스. 점 사이마다 그 점에서 끝나는 수평 30m 창의 경사로 등가 거리를 쌓고, 구간 이동 시간 / 등가 거리로 낸다.
     * 처음 30m 안의 점은 첫 창의 경사를 쓴다. 점이 2개 미만이거나 창을 하나도 못 만들면 빈 목록이다.
     */
    fun splits(
        points: List<GapPoint>,
        splitMeters: Double = 1_000.0,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): List<Split> {
        if (points.size < 2) return emptyList()
        val grades = trailingGrades(points, config)
        val firstKnown = grades.firstOrNull { it != null } ?: return emptyList()
        val total = points.last().distanceMeters
        val count = kotlin.math.ceil(total / splitMeters).toInt()
        val gapDistance = DoubleArray(count)
        val moving = DoubleArray(count)
        for (j in 1 until points.size) {
            val from = points[j - 1]
            val to = points[j]
            val factor = factor(grades[j] ?: firstKnown, config)
            apportion(from.distanceMeters, to.distanceMeters, splitMeters, count) { index, share ->
                gapDistance[index] += (to.distanceMeters - from.distanceMeters) * share * factor
                moving[index] += (to.movingMs - from.movingMs) * share
            }
        }
        return (0 until count).mapNotNull { index ->
            val distance = minOf(splitMeters, total - index * splitMeters)
            if (distance <= 0) return@mapNotNull null
            val equivalent = gapDistance[index]
            Split(
                index = index,
                distanceMeters = distance,
                movingMs = moving[index].toLong(),
                paceSecPerKm = if (equivalent > 0 && moving[index] > 0) moving[index] / equivalent else null,
            )
        }
    }

    /**
     * 점 사이 GAP 등가 거리(m). [splits]와 같은 경사 규칙(그 점에서 끝나는 수평 30m 창, 처음 30m 안은 첫 창의 경사)이다.
     * 길이는 `points.size - 1`이고, 점이 2개 미만이거나 창을 하나도 못 만들면 null이다. 009 1분 창·008 판정이 쓴다.
     */
    fun segmentGapDistances(
        points: List<GapPoint>,
        config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    ): List<Double>? {
        if (points.size < 2) return null
        val grades = trailingGrades(points, config)
        val firstKnown = grades.firstOrNull { it != null } ?: return null
        return (1 until points.size).map { j ->
            (points[j].distanceMeters - points[j - 1].distanceMeters) * factor(grades[j] ?: firstKnown, config)
        }
    }

    /** 각 점에서 끝나는 수평 [TrackingRuleConfig.gapMinHorizontalMeters] 이상 창의 경사. 창을 못 만들면 null. */
    internal fun trailingGrades(
        points: List<GapPoint>,
        config: TrackingRuleConfig,
    ): List<Double?> {
        var start = 0
        return points.indices.map { j ->
            while (start + 1 < j && points[j].distanceMeters - points[start + 1].distanceMeters >= config.gapMinHorizontalMeters) start += 1
            val horizontal = points[j].distanceMeters - points[start].distanceMeters
            if (horizontal < config.gapMinHorizontalMeters) null else (points[j].altitudeMeters - points[start].altitudeMeters) / horizontal
        }
    }

    // [from, to] 거리 구간을 구간 번호별 비율로 나눈다.
    private inline fun apportion(
        from: Double,
        to: Double,
        splitMeters: Double,
        count: Int,
        add: (Int, Double) -> Unit,
    ) {
        val span = to - from
        if (span <= 0) return
        var cursor = from
        while (cursor < to) {
            val index = (cursor / splitMeters).toInt().coerceAtMost(count - 1)
            val end = minOf(to, (index + 1) * splitMeters).let { if (it <= cursor) to else it }
            add(index, (end - cursor) / span)
            cursor = end
        }
    }
}

/**
 * 달리는 중 GAP(1Hz `RunSample.liveGap`). 최근 수평 30m 이상 창의 경사로 지금 페이스를 보정한다.
 * 창이 30m 미만이거나 고도가 없으면 null이다. 실시간 게이지·음성에는 쓰지 않는다(008 판정 입력).
 */
class LiveGapWindow(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    private val window = ArrayDeque<GapPoint>()

    fun add(point: GapPoint) {
        window.addLast(point)
        // 30m 창을 만들 수 있는 가장 최근 시작점 앞은 버린다.
        while (window.size > 2 && point.distanceMeters - window[1].distanceMeters >= config.gapMinHorizontalMeters) window.removeFirst()
    }

    fun reset() = window.clear()

    fun grade(): Double? {
        if (window.size < 2) return null
        val first = window.first()
        val last = window.last()
        val horizontal = last.distanceMeters - first.distanceMeters
        if (horizontal < config.gapMinHorizontalMeters) return null
        return (last.altitudeMeters - first.altitudeMeters) / horizontal
    }

    fun current(
        paceSecPerKm: Double?,
        source: AltitudeSource,
    ): LiveGap? {
        val pace = paceSecPerKm ?: return null
        val grade = grade() ?: return null
        val clamped = grade.coerceIn(-config.gapGradeLimit, config.gapGradeLimit)
        return LiveGap(GapCalculator.gapPace(pace, clamped, config), clamped, source)
    }
}

/** GNSS 고도 5점 중앙값 평활(research 9절). 기압 고도가 있으면 그것을 쓴다. */
class AltitudeSmoother(
    private val size: Int = 5,
) {
    private val values = ArrayDeque<Double>()

    fun add(altitude: Double): Double {
        values.addLast(altitude)
        while (values.size > size) values.removeFirst()
        return values.sorted()[values.size / 2]
    }

    fun reset() = values.clear()
}
