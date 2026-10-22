package com.learnrun.core.domain.report.chart

import java.time.Instant
import kotlin.math.abs

// 지표 그래프 데이터(data-model 2절). 저장하지 않고 ChartSeriesBuilder가 기록에서 매번 만든다.

/** 그래프 지표. 단위는 PACE·GAP 초/km, CADENCE 걸음/분, ELEVATION m, HEART_RATE bpm이다. */
enum class Metric {
    PACE,
    GAP,
    CADENCE,
    ELEVATION,
    HEART_RATE,
}

data class ChartPoint(
    val at: Instant,
    val value: Double,
)

/** [start]~[end] 시각 구간. */
data class TimeRange(
    val start: Instant,
    val end: Instant,
)

/**
 * 지표 하나의 선. [display]는 화면에 그릴 점(지표당 `chartMaxPoints` 이하), [raw]는 커서 값을 찾는 원본이다.
 * [gaps]는 값이 없는 구간이라 선을 끊는다. 시작 시각 순이고 서로 겹치지 않는다.
 */
data class Series(
    val metric: Metric,
    val display: List<ChartPoint>,
    val raw: List<ChartPoint>,
    val gaps: List<TimeRange>,
) {
    init {
        assert(gaps.zipWithNext().all { (a, b) -> a.end <= b.start }) { "gaps는 시작 시각 순이고 겹치지 않아야 한다: $gaps" }
    }

    /**
     * 커서 시각 [at]에 가장 가까운 원본 점. [raw]에서 이진 탐색한다(FR-026).
     * 값이 없는 구간 안이거나, 원본이 비었거나, 가장 가까운 점이 [ChartSeriesBuilder.SAMPLE_GAP_MS]보다 멀면 null이다.
     */
    fun valueAt(at: Instant): ChartPoint? {
        if (raw.isEmpty() || gaps.covers(at)) return null
        var low = 0
        var high = raw.size
        // at 이상인 첫 점.
        while (low < high) {
            val mid = (low + high) ushr 1
            if (raw[mid].at < at) low = mid + 1 else high = mid
        }
        val after = raw.getOrNull(low)
        val before = raw.getOrNull(low - 1)
        val nearest =
            when {
                after == null -> before
                before == null -> after
                at.toEpochMilli() - before.at.toEpochMilli() <= after.at.toEpochMilli() - at.toEpochMilli() -> before
                else -> after
            } ?: return null
        return nearest.takeIf { abs(nearest.at.toEpochMilli() - at.toEpochMilli()) <= ChartSeriesBuilder.SAMPLE_GAP_MS }
    }
}

/** 시작 시각 순이고 겹치지 않는 구간 목록에서 [at]을 양 끝을 빼고 품은 구간이 있는지 이진 탐색한다. */
internal fun List<TimeRange>.covers(at: Instant): Boolean {
    var low = 0
    var high = size
    // start가 at 이상인 첫 구간.
    while (low < high) {
        val mid = (low + high) ushr 1
        if (this[mid].start < at) low = mid + 1 else high = mid
    }
    return getOrNull(low - 1)?.let { at < it.end } ?: false
}

enum class BandKind {
    // 페이스 그래프의 y 범위 띠. 시각은 시간축 전체다.
    TARGET_RANGE,
    FIRST_KM,
    AFTER_FATIGUE,
    HEADWIND,
    PAUSE,
    FAST,
    RECOVERY,
}

/** y 범위. [TARGET_RANGE][BandKind.TARGET_RANGE]는 빠른 쪽 [min]~느린 쪽 [max] 초/km다. */
data class ValueRange(
    val min: Double,
    val max: Double,
)

/** 배경 띠. 시각은 기록의 구간 값을 그대로 쓴다(SC-007). [valueRange]는 y 범위 띠에만 있다. */
data class Band(
    val kind: BandKind,
    val start: Instant,
    val end: Instant,
    val valueRange: ValueRange? = null,
)

/** 모든 차트가 같이 쓰는 [timeAxis]와 지표별 선, 배경 띠. 값이 없는 지표는 [series]에서 빠진다. */
data class ChartData(
    val series: Map<Metric, Series>,
    val bands: List<Band>,
    val timeAxis: TimeRange,
)
