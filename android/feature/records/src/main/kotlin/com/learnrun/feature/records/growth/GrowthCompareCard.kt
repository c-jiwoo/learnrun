package com.learnrun.feature.records.growth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunStatusPill
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthPoint
import com.learnrun.core.domain.records.GrowthStartGoal
import com.learnrun.feature.records.R
import com.learnrun.feature.records.durationText
import com.learnrun.feature.records.fixedDurationText
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

/** 카드 머리. 제목은 Jua, 오른쪽에 작은 보조 글을 둘 수 있다. */
@Composable
internal fun GrowthCardHeader(
    title: String,
    trailing: String? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary)
        trailing?.let { Text(it, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary) }
    }
}

@Composable
internal fun growthCardArrangement(): Arrangement.Vertical = Arrangement.spacedBy(LearnRunTheme.spacing.md)

/**
 * 변화 카드. 시간 고정은 "거리 변화", 거리 고정은 "시간 변화"다. 값이 있는 첫 점과 마지막 점을 나란히 두고,
 * 첫 값 밑에 "처음 기록", 마지막 값 밑에 차이를 둔다.
 * 값이 하나 이하면 지금 화면은 첫 스테이지 목표([startGoal])를 보인다. 이전 목표 화면([startGoal]이 null)은 값이 하나면
 * 같은 좌우 모양에 오른쪽을 "–"·"다음 기록"으로 비워 두고, 없으면 빈 안내를 보인다.
 */
@Composable
internal fun GrowthCompareCard(
    track: GrowthTrack,
    startGoal: GrowthStartGoal?,
) {
    val values = track.values
    LearnRunCard(Modifier.fillMaxWidth().testTag("growth_compare"), verticalArrangement = growthCardArrangement()) {
        GrowthCardHeader(stringResource(compareTitle(track.metric)))
        // 비교는 값이 두 개부터 한다. 하나 이하면 지금 화면은 첫 스테이지 목표를 보인다(2026-11-17).
        when {
            values.size >= 2 -> CompareValues(track.metric, values.first(), values.last())
            startGoal != null -> FirstGoal(track.metric, startGoal)
            values.isNotEmpty() -> CompareValues(track.metric, values.first(), values.last())
            else -> GrowthNote(stringResource(R.string.growth_past_empty))
        }
    }
}

private fun compareTitle(metric: GrowthMetric): Int =
    if (metric.isTime) R.string.growth_compare_title_time else R.string.growth_compare_title_distance

@Composable
private fun CompareValues(
    metric: GrowthMetric,
    first: GrowthPoint,
    last: GrowthPoint,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    if (first == last) {
        // 값이 하나면 비교 모양을 그대로 두고 오른쪽만 비워 둔다. 값과 "–", 두 알약이 각각 같은 줄에 선다(2026-11-17).
        CompareLayout(
            first = {
                PointValue(
                    metric,
                    first.value!!,
                    typography.numberLarge,
                    typography.numberStat,
                    colors.primaryText,
                    Modifier.testTag("growth_compare_first"),
                )
            },
            arrow = {
                Icon(
                    painterResource(DesignR.drawable.ic_lucide_arrow_right),
                    contentDescription = null,
                    tint = colors.textDisabled,
                    modifier = Modifier.size(LearnRunTheme.sizes.controlIcon),
                )
            },
            latest = {
                Text(
                    stringResource(R.string.growth_compare_next_empty),
                    Modifier.testTag("growth_compare_next"),
                    style = typography.numberLarge,
                    color = colors.textDisabled,
                )
            },
            firstPill = { FirstRecordPill() },
            latestPill = {
                LearnRunStatusPill(stringResource(R.string.growth_compare_next_record), tone = LearnRunStatusPillTone.GRAY, small = true)
            },
        )
        return
    }
    val (text, tone) = deltaText(metric, first.value!!, last.value!!)
    CompareLayout(
        first = {
            PointValue(
                metric,
                first.value!!,
                typography.numberTitle,
                typography.numberSmall,
                colors.textSecondary,
                Modifier.testTag("growth_compare_first"),
            )
        },
        arrow = {
            Icon(
                painterResource(DesignR.drawable.ic_lucide_arrow_right),
                contentDescription = null,
                tint = colors.textDisabled,
                modifier = Modifier.size(LearnRunTheme.sizes.controlIcon),
            )
        },
        latest = {
            PointValue(
                metric,
                last.value!!,
                typography.numberLarge,
                typography.numberStat,
                colors.primaryText,
                Modifier.testTag("growth_compare_latest"),
            )
        },
        firstPill = { FirstRecordPill() },
        latestPill = { LearnRunStatusPill(text, Modifier.testTag("growth_compare_delta"), tone = tone, small = true) },
    )
}

/**
 * 처음 값은 왼쪽 끝, 최근 값은 오른쪽 끝, 화살표는 가운데에 둔다. 세 칸은 가장 높은 값(최근 값)의 줄 안에서 세로 가운데에 맞춘다.
 * 알약은 그 아래 한 줄에 두고, 각 값의 가로 가운데에 맞춘다.
 */
@Composable
private fun CompareLayout(
    first: @Composable () -> Unit,
    arrow: @Composable () -> Unit,
    latest: @Composable () -> Unit,
    firstPill: @Composable () -> Unit,
    latestPill: @Composable () -> Unit,
) {
    val gap = LearnRunTheme.spacing.xs
    Layout(
        contents = listOf(first, arrow, latest, firstPill, latestPill),
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val (firstValue, arrowIcon, latestValue, firstTag, latestTag) = measurables.map { it.first().measure(loose) }
        val width = constraints.maxWidth
        val rowHeight = maxOf(firstValue.height, arrowIcon.height, latestValue.height)
        val pillHeight = maxOf(firstTag.height, latestTag.height)
        val gapPx = gap.roundToPx()
        val leftWidth = maxOf(firstValue.width, firstTag.width)
        val rightWidth = maxOf(latestValue.width, latestTag.width)
        layout(width, rowHeight + gapPx + pillHeight) {
            val pillTop = rowHeight + gapPx
            firstValue.place((leftWidth - firstValue.width) / 2, (rowHeight - firstValue.height) / 2)
            firstTag.place((leftWidth - firstTag.width) / 2, pillTop + (pillHeight - firstTag.height) / 2)
            val rightStart = width - rightWidth
            latestValue.place(rightStart + (rightWidth - latestValue.width) / 2, (rowHeight - latestValue.height) / 2)
            latestTag.place(rightStart + (rightWidth - latestTag.width) / 2, pillTop + (pillHeight - latestTag.height) / 2)
            val arrowX = (leftWidth + rightStart - arrowIcon.width) / 2
            arrowIcon.place(arrowX, (rowHeight - arrowIcon.height) / 2)
        }
    }
}

@Composable
private fun FirstRecordPill() {
    LearnRunStatusPill(stringResource(R.string.growth_compare_first_record), tone = LearnRunStatusPillTone.GRAY, small = true)
}

/** 값과 단위. 거리는 "4.48" 뒤에 작은 "km"를, 완주 기록은 "33:12"만 둔다. */
@Composable
private fun PointValue(
    metric: GrowthMetric,
    value: Double,
    numberStyle: TextStyle,
    unitStyle: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(modifier) {
        if (metric.isTime) {
            Text(durationText(value.roundToLong()), style = numberStyle, color = color)
        } else {
            Text(kmNumber(value), Modifier.alignByBaseline(), style = numberStyle, color = color)
            Text(stringResource(R.string.growth_unit_km), Modifier.alignByBaseline(), style = unitStyle, color = color)
        }
    }
}

/**
 * 차이 알약. 거리 "+0.86km"/"−0.12km", 완주 기록 "−5:28"/"+0:40", 이어 달린 시간 "+4:40"/"−0:30".
 * 부호는 값이 늘었는지 줄었는지, 색은 좋아졌으면 초록, 아니면 회색이다.
 */
@Composable
private fun deltaText(
    metric: GrowthMetric,
    first: Double,
    last: Double,
): Pair<String, LearnRunStatusPillTone> {
    val tone = if (improvement(metric, first, last) > 0) LearnRunStatusPillTone.GREEN else LearnRunStatusPillTone.GRAY
    val change = last - first
    if (metric.isTime) {
        val seconds = (abs(change) / MS_PER_SECOND).roundToLong()
        val span = minuteSecondText(seconds)
        return when {
            seconds == 0L -> span to LearnRunStatusPillTone.GRAY
            change < 0 -> stringResource(R.string.growth_compare_delta_faster, span) to tone
            else -> stringResource(R.string.growth_compare_delta_slower, span) to tone
        }
    }
    val km = kmNumber(abs(change))
    return when {
        km == "0" -> kmText(0.0) to LearnRunStatusPillTone.GRAY
        change > 0 -> stringResource(R.string.growth_compare_delta_more_km, km) to tone
        else -> stringResource(R.string.growth_compare_delta_less_km, km) to tone
    }
}

/** 아직 값이 없을 때 출발점. 첫 측정으로 정한 첫 스테이지 목표를 보인다. */
@Composable
private fun FirstGoal(
    metric: GrowthMetric,
    start: GrowthStartGoal,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.inset
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.selectedSurface)
            .border(LearnRunTheme.sizes.selectionBorder, colors.focusLip, shape)
            .padding(spacing.md)
            .testTag("growth_first_goal"),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        LearnRunStatusPill(
            stringResource(R.string.growth_first_goal_tag, start.stageNumber),
            tone = LearnRunStatusPillTone.PRIMARY,
            small = true,
        )
        FirstGoalValue(metric, start)
    }
}

@Composable
private fun FirstGoalValue(
    goalMetric: GrowthMetric,
    start: GrowthStartGoal,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    // 버티기는 늘리기·줄이기와 같은 모양으로 보인다: "9분 동안 1.05km", "1.1km를 9:21 안에".
    val (metric, goal) = shownGoal(goalMetric, start)
    Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        val label = Modifier.alignByBaseline()
        when (metric) {
            GrowthMetric.RECORD_ACTUAL -> {
                Text(
                    stringResource(R.string.growth_first_goal_record, goal.distanceMeters?.let { kmText(it) }.orEmpty()),
                    label,
                    style = typography.label,
                    color = colors.textStrong,
                )
                Text(durationText(goal.targetTimeMs), label, style = typography.numberTitle, color = colors.primaryText)
                Text(stringResource(R.string.growth_first_goal_record_suffix), label, style = typography.label, color = colors.textStrong)
            }

            GrowthMetric.CONTINUOUS_TIME -> {
                Text(durationText(goal.durationMs), label, style = typography.numberTitle, color = colors.primaryText)
            }

            else -> {
                if (metric == GrowthMetric.FIXED_TIME_DISTANCE) {
                    Text(
                        stringResource(R.string.growth_first_goal_duration, fixedDurationText(goal.durationMs)),
                        label,
                        style = typography.label,
                        color = colors.textStrong,
                    )
                }
                goal.distanceMeters?.let {
                    Row(label) {
                        Text(kmNumber(it), Modifier.alignByBaseline(), style = typography.numberTitle, color = colors.primaryText)
                        Text(
                            stringResource(R.string.growth_unit_km),
                            Modifier.alignByBaseline(),
                            style = typography.numberStat,
                            color = colors.primaryText,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 버티기 1단계 목표에 저장된 시간(거리) 하나와 목표 페이스 범위의 가운데로 늘리기·줄이기 목표 모양을 만든다.
 * 스테이지 탭이 같은 목표에 보이는 예상 거리·시간과 같은 계산이다. 페이스가 없으면 저장된 목표 그대로다.
 */
private fun shownGoal(
    metric: GrowthMetric,
    start: GrowthStartGoal,
): Pair<GrowthMetric, Goal> {
    val goal = start.goal
    val pace = start.holdPace ?: return metric to goal
    val secondsPerKm = (pace.fastSecPerKm + pace.slowSecPerKm) / 2
    return when (metric) {
        GrowthMetric.CONTINUOUS_TIME -> {
            goal.durationMs?.let { GrowthMetric.FIXED_TIME_DISTANCE to goal.copy(distanceMeters = it / secondsPerKm) }
        }

        GrowthMetric.CONTINUOUS_DISTANCE -> {
            goal.distanceMeters?.let { GrowthMetric.RECORD_ACTUAL to goal.copy(targetTimeMs = (it * secondsPerKm).roundToLong()) }
        }

        else -> {
            null
        }
    } ?: (metric to goal)
}

@Composable
internal fun GrowthNote(text: String) {
    Text(text, style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textSecondary)
}

internal fun GrowthPoint.date(): LocalDate = localDate ?: at.localDate(zoneId ?: ZoneId.systemDefault())

private const val MS_PER_SECOND = 1_000.0
