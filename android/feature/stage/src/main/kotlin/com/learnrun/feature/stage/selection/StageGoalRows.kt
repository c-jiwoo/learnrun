package com.learnrun.feature.stage.selection

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.feature.stage.R
import com.learnrun.feature.stage.distanceText
import com.learnrun.feature.stage.durationText
import com.learnrun.feature.stage.fixedGoalText
import com.learnrun.feature.stage.stageGoalText
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 이번 러닝 목표 줄. 005 시작 화면 선택 패널과 홈 단계 시트가 같이 쓴다(2026-11-11 S15P31E104-529).
 * 첫 줄은 고정값만(늘리기 "30분", 줄이기 "3km"), 셋째 줄은 그 단계 목표(늘리기 "목표 거리 3.59km", 줄이기 "목표 기록 20분")를 둔다.
 * 단계 목표가 고정값 하나뿐이면 셋째 줄에 목표 페이스 범위로 환산한 예상 거리(시간)를 둔다. 예상 값은 저장하지 않는다.
 * 버티기와 기록 줄이기는 목표 문장 하나로 보이고 환산 줄을 두지 않는다.
 * [plainHold]면 버티기 첫 줄에서 "쉬지 않고"를 빼고 고정값만 쓴다(005 시작 화면, 2026-11-16).
 */
@Composable
internal fun StageGoalRows(
    goal: Goal,
    pace: PaceRange,
    kind: JourneyKind?,
    modifier: Modifier = Modifier,
    plainHold: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val split = splitGoal(goal, kind)
    val goalLabel =
        when (goal.axis) {
            Axis.DURATION -> R.string.stage_selection_goal_duration_label
            Axis.DISTANCE -> R.string.stage_selection_goal_distance_label
            Axis.RECORD -> R.string.stage_selection_goal_record_label
            Axis.WEIGHT -> error("체중 목표는 스테이지 목표가 아니다")
        }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.field)
                .padding(horizontal = spacing.lg, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        val first =
            when (split) {
                SplitGoal.EXTEND -> durationText(requireNotNull(goal.durationMs))
                SplitGoal.REDUCE -> distanceText(requireNotNull(goal.distanceMeters))
                null -> if (plainHold && kind == JourneyKind.HOLD) fixedGoalText(goal) else stageGoalText(goal, kind)
            }
        GoalLine(stringResource(goalLabel), AnnotatedString(first), colors.textPrimary, "stage_selection_goal")
        GoalLine(stringResource(R.string.stage_selection_pace_label), paceText(pace), colors.primaryText, "stage_selection_pace")
        when (split) {
            SplitGoal.EXTEND -> {
                val distance = distanceText(requireNotNull(goal.distanceMeters))
                GoalLine(
                    stringResource(R.string.stage_selection_target_distance_label),
                    AnnotatedString(distance),
                    colors.textPrimary,
                    TARGET_TAG,
                )
            }

            SplitGoal.REDUCE -> {
                val record = durationText(requireNotNull(goal.targetTimeMs))
                GoalLine(
                    stringResource(R.string.stage_selection_target_record_label),
                    AnnotatedString(record),
                    colors.textPrimary,
                    TARGET_TAG,
                )
            }

            null -> {
                expectedLine(goal, pace)?.let { (label, value) ->
                    GoalLine(stringResource(label), AnnotatedString(value), colors.textPrimary, "stage_selection_expected")
                }
            }
        }
    }
}

private enum class SplitGoal { EXTEND, REDUCE }

/** 늘리기(시간 고정 + 목표 거리)와 줄이기(거리 고정 + 목표 기록)만 고정값과 단계 목표를 나눠 보인다. */
private fun splitGoal(
    goal: Goal,
    kind: JourneyKind?,
): SplitGoal? =
    when {
        kind == JourneyKind.HOLD -> null
        goal.axis == Axis.DURATION && goal.durationMs != null && goal.distanceMeters != null -> SplitGoal.EXTEND
        goal.axis == Axis.DISTANCE && goal.distanceMeters != null && goal.targetTimeMs != null -> SplitGoal.REDUCE
        else -> null
    }

@Composable
private fun GoalLine(
    label: String,
    value: AnnotatedString,
    color: Color,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = LearnRunTheme.typography.labelSmall, color = LearnRunTheme.colors.textStrong, modifier = Modifier.weight(1f))
        Text(value, style = LearnRunTheme.typography.numberMedium, color = color, modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun paceText(pace: PaceRange): AnnotatedString {
    val time = LocalTimeFormatter.current
    val range = stringResource(R.string.stage_selection_pace_range, time.pace(pace.fastSecPerKm), time.pace(pace.slowSecPerKm))
    val unit = stringResource(R.string.stage_selection_pace_unit)
    val unitStyle = LearnRunTheme.typography.caption.toSpanStyle()
    return buildAnnotatedString {
        append(range)
        withStyle(unitStyle) { append(unit) }
    }
}

/** 시간 목표는 목표 페이스 범위로 달렸을 때의 거리, 거리 목표는 걸리는 시간을 "약 a~b"로 환산한다. 같은 값이면 하나만 쓴다. */
@Composable
private fun expectedLine(
    goal: Goal,
    pace: PaceRange,
): Pair<Int, String>? {
    val fast = pace.fastSecPerKm
    val slow = pace.slowSecPerKm
    return when (goal.axis) {
        Axis.DURATION -> {
            val seconds = requireNotNull(goal.durationMs) / MILLIS_PER_SECOND
            val low = kilometers(seconds / slow)
            val high = kilometers(seconds / fast)
            val text =
                if (low == high) {
                    stringResource(R.string.stage_selection_expected_km, low)
                } else {
                    stringResource(R.string.stage_selection_expected_km_range, low, high)
                }
            R.string.stage_selection_expected_distance_label to text
        }

        Axis.DISTANCE -> {
            val km = requireNotNull(goal.distanceMeters) / METERS_PER_KM
            val low = (km * fast / SECONDS_PER_MINUTE).roundToInt()
            val high = (km * slow / SECONDS_PER_MINUTE).roundToInt()
            val text =
                if (low == high) {
                    stringResource(R.string.stage_selection_expected_minutes, low)
                } else {
                    stringResource(R.string.stage_selection_expected_minutes_range, low, high)
                }
            R.string.stage_selection_expected_time_label to text
        }

        Axis.RECORD, Axis.WEIGHT -> {
            null
        }
    }
}

private fun kilometers(value: Double): String = String.format(Locale.KOREA, "%.1f", value)

internal const val TARGET_TAG = "stage_selection_target"
private const val MILLIS_PER_SECOND = 1_000.0
private const val METERS_PER_KM = 1_000.0
private const val SECONDS_PER_MINUTE = 60.0
