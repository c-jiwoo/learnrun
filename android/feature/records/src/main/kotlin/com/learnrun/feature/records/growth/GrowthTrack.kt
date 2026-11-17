package com.learnrun.feature.records.growth

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.feature.records.R
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.fixedDurationText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 성장세 화면이 그리는 한 줄. 시간 고정은 고정 시간 안 거리, 거리 고정은 실측 완주 기록, 이전 규칙 달리는 거리는 거리 계열을 쓴다.
 * 버티기 여정은 쉬지 않고 이어 달린 시간·거리를 같은 모양으로 그린다. 값 글과 좋아지는 방향은 [metric]으로 정한다.
 * 측정 지속 시간·도전 이동 시간 계열은 보이지 않는다.
 */
internal data class GrowthTrack(
    val axis: Axis,
    val metric: GrowthMetric,
    val fixedDurationMs: Long?,
    val targetDistanceMeters: Double?,
    val points: List<GrowthPoint>,
    val connectPoints: Boolean,
) {
    val values: List<GrowthPoint> get() = points.filter { it.hasValue }
}

internal val GrowthPoint.hasValue: Boolean get() = valueState == GrowthValueState.VALUE && value != null

/** 성장세 축. 축이 아직 없거나 체중이면 시간 고정으로 본다. */
internal fun displayAxis(axis: Axis?): Axis = if (axis == null || axis == Axis.WEIGHT) Axis.DURATION else axis

internal fun mainMetric(
    axis: Axis,
    hold: Boolean = false,
): GrowthMetric =
    when (axis) {
        Axis.RECORD -> if (hold) GrowthMetric.CONTINUOUS_DISTANCE else GrowthMetric.RECORD_ACTUAL
        Axis.DISTANCE -> GrowthMetric.DISTANCE
        else -> if (hold) GrowthMetric.CONTINUOUS_TIME else GrowthMetric.FIXED_TIME_DISTANCE
    }

/** 지금 여정이 버티기인가. 빌더(`GrowthSeriesBuilder.current`)처럼 끝나지 않은 여정 중 마지막을 지금 여정으로 본다. */
internal val GrowthView.holdNow: Boolean get() = journeys.values.lastOrNull { it.endedAt == null }?.kind == JourneyKind.HOLD

internal fun growthTrack(
    view: GrowthView,
    axis: Axis = displayAxis(view.axis),
    hold: Boolean = view.holdNow,
): GrowthTrack {
    val metric = mainMetric(axis, hold)
    val candidates = view.series.filter { it.key.metric == metric }
    val picked =
        when (axis) {
            Axis.DURATION -> candidates.firstOrNull { it.key.fixedDurationMs == view.fixedDurationMs }
            Axis.RECORD -> candidates.firstOrNull { it.key.targetDistanceMeters == view.targetDistanceMeters }
            else -> null
        } ?: candidates.firstOrNull()
    val goal = view.startGoal?.goal
    return GrowthTrack(
        axis = axis,
        metric = metric,
        fixedDurationMs = view.fixedDurationMs ?: picked?.key?.fixedDurationMs ?: goal?.durationMs,
        targetDistanceMeters = view.targetDistanceMeters ?: picked?.key?.targetDistanceMeters ?: goal?.distanceMeters,
        points = picked?.points.orEmpty().sortedBy { it.at },
        connectPoints = picked?.connectPoints ?: true,
    )
}

/** 값이 시간인가(완주 기록·이어 달린 시간). 아니면 거리다. */
internal val GrowthTrack.isTimeValue: Boolean get() = metric.isTime

internal fun Instant.localDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate = atZone(zone).toLocalDate()

/** "4.15", "5", "3.62"처럼 소수 둘째 자리까지, 끝의 0은 뺀다. */
internal fun kmNumber(meters: Double): String =
    String
        .format(Locale.US, "%.2f", meters / METERS_PER_KM)
        .trimEnd('0')
        .trimEnd('.')

/** 누적 거리처럼 큰 거리는 소수 첫째 자리까지("52.3"). */
internal fun kmOneDecimal(meters: Double): String = String.format(Locale.US, "%.1f", meters / METERS_PER_KM)

/** 페이스 8'17". */
internal fun paceMark(secondsPerKm: Double): String {
    val total = secondsPerKm.roundToInt()
    return String.format(Locale.US, "%d'%02d\"", total / SECONDS_PER_MINUTE, total % SECONDS_PER_MINUTE)
}

internal fun dotDate(date: LocalDate): String = "${date.monthValue}.${date.dayOfMonth}"

/** 차이가 0이 아니면 좋아진 쪽이 양수인 차이. 완주 기록은 시간이 줄수록, 나머지는 값이 늘수록 좋다. */
internal fun improvement(
    metric: GrowthMetric,
    first: Double,
    latest: Double,
): Double = if (metric.lowerIsBetter) first - latest else latest - first

@Composable
internal fun kmText(meters: Double): String = stringResource(R.string.growth_km, kmNumber(meters))

@Composable
internal fun monthDayText(date: LocalDate): String = stringResource(R.string.growth_month_day, date.monthValue, date.dayOfMonth)

/** "5분 28초", "45초", "5분". */
@Composable
internal fun spanText(seconds: Long): String {
    val minutes = (seconds / SECONDS_PER_MINUTE).toInt()
    val rest = (seconds % SECONDS_PER_MINUTE).toInt()
    return when {
        minutes == 0 -> stringResource(R.string.growth_seconds, rest)
        rest == 0 -> stringResource(R.string.record_minutes, minutes)
        else -> stringResource(R.string.growth_minutes_seconds, minutes, rest)
    }
}

/** 차이 알약의 시간. "5:28", "0:40". */
internal fun minuteSecondText(seconds: Long): String =
    String.format(Locale.US, "%d:%02d", seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)

/** 점 하나의 값. 완주 기록·이어 달린 시간은 시간, 나머지는 거리다. */
@Composable
internal fun growthValueText(
    metric: GrowthMetric,
    value: Double,
): String = if (metric.isTime) durationText(value.roundToLong()) else kmText(value)

/** 목표 문구. 시간 고정 "30분 4.40km", 거리 고정 "5km 43:53", 이전 거리 "3km". */
@Composable
internal fun growthGoalText(goal: Goal): String =
    when (goal.axis) {
        Axis.DURATION -> {
            listOfNotNull(goal.durationMs?.let { fixedDurationText(it) }, goal.distanceMeters?.let { kmText(it) }).joinToString(" ")
        }

        Axis.RECORD -> {
            listOfNotNull(goal.distanceMeters?.let { kmText(it) }, goal.targetTimeMs?.let { durationText(it) }).joinToString(" ")
        }

        Axis.DISTANCE -> {
            goal.distanceMeters?.let { kmText(it) }.orEmpty()
        }

        Axis.WEIGHT -> {
            ""
        }
    }

/** 목표 칩의 값. 시간 고정은 고정 시간, 그 밖은 목표 거리다. */
@Composable
internal fun goalChipValue(
    axis: Axis,
    goal: Goal,
): String =
    if (axis == Axis.DURATION) {
        fixedDurationText(goal.durationMs)
    } else {
        goal.distanceMeters?.let { kmText(it) } ?: growthGoalText(goal)
    }

internal fun nearestIndex(
    count: Int,
    position: Double,
): Int = (0 until count).minByOrNull { abs(it - position) } ?: 0

internal const val METERS_PER_KM = 1_000.0
internal const val SECONDS_PER_MINUTE = 60
