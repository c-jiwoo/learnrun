package com.learnrun.feature.stage

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.theme.WhiteGlassStyle
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.RunSlotKind
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun stageAxisText(axis: Axis): String =
    stringResource(
        when (axis) {
            Axis.DURATION -> R.string.stage_axis_duration
            Axis.DISTANCE -> R.string.stage_axis_distance
            Axis.RECORD -> R.string.stage_axis_record
            Axis.WEIGHT -> error("체중 목표는 스테이지 축이 아니다")
        },
    )

@Composable
internal fun runKindText(kind: RunSlotKind): String =
    stringResource(
        when (kind) {
            RunSlotKind.MAINTENANCE -> R.string.stage_kind_maintenance
            RunSlotKind.CHALLENGE -> R.string.stage_kind_challenge
        },
    )

/**
 * 단계·여정 목표 글. 여정 종류별로 "30분 동안 3.97km"(늘리기), "10km 75분 59초"(줄이기), "쉬지 않고 9분"(버티기)로 쓴다(FR-004).
 * 늘리기·줄이기는 목표 모양(고정 시간 + 거리, 고정 거리 + 기록)으로 알 수 있고, 버티기는 모양이 stage-1.x 시간·거리 목표와 같아
 * [kind]로 구분한다. 여정이 없는 stage-1.x 사다리는 [kind] 없이 예전 글을 쓴다.
 */
@Composable
internal fun stageGoalText(
    goal: Goal,
    kind: JourneyKind? = null,
): String {
    val duration = goal.durationMs
    val distance = goal.distanceMeters
    val record = goal.targetTimeMs
    return when {
        kind == JourneyKind.HOLD -> {
            stringResource(R.string.stage_goal_hold, fixedGoalText(goal))
        }

        goal.axis == Axis.DURATION && duration != null && distance != null -> {
            stringResource(R.string.stage_goal_extend, durationText(duration), distanceText(distance))
        }

        goal.axis == Axis.DISTANCE && distance != null && record != null -> {
            stringResource(R.string.stage_goal_reduce, distanceText(distance), durationText(record))
        }

        goal.axis == Axis.DURATION -> {
            durationText(requireNotNull(duration))
        }

        goal.axis == Axis.DISTANCE -> {
            distanceText(requireNotNull(distance))
        }

        goal.axis == Axis.RECORD -> {
            stringResource(R.string.stage_goal_record, distanceText(requireNotNull(distance)), durationText(requireNotNull(record)))
        }

        else -> {
            error("체중 목표는 스테이지 목표가 아니다")
        }
    }
}

/** 여정 종류 이름(늘리기·줄이기·버티기). */
@Composable
internal fun journeyKindText(kind: JourneyKind): String =
    stringResource(
        when (kind) {
            JourneyKind.EXTEND -> R.string.stage_journey_kind_extend
            JourneyKind.REDUCE -> R.string.stage_journey_kind_reduce
            JourneyKind.HOLD -> R.string.stage_journey_kind_hold
        },
    )

/** 여정 고정값 글("30분", "10km"). 고정값은 시간이나 거리 하나만 담는다. */
@Composable
internal fun fixedGoalText(fixed: Goal): String =
    fixed.durationMs?.let { durationText(it) } ?: distanceText(requireNotNull(fixed.distanceMeters))

@Composable
internal fun stageGoalAnnotatedText(goal: Goal): AnnotatedString {
    val text = stageGoalText(goal)
    return buildAnnotatedString {
        text.forEach { character ->
            if (character.isDigit() || character == '.' || character == ',') {
                withStyle(WhiteGlassStyle.targetNumber.toSpanStyle()) { append(character) }
            } else {
                append(character)
            }
        }
    }
}

@Composable
internal fun distanceText(meters: Double): String = stringResource(R.string.stage_goal_kilometers, number(meters / 1_000))

@Composable
internal fun durationText(milliseconds: Long): String {
    val seconds = milliseconds / 1_000
    val minutes = seconds / 60
    val remainder = seconds % 60
    return when {
        remainder == 0L -> stringResource(R.string.stage_goal_minutes, number(minutes.toDouble()))
        minutes == 0L -> stringResource(R.string.stage_goal_seconds, number(remainder.toDouble()))
        else -> stringResource(R.string.stage_goal_minutes_seconds, number(minutes.toDouble()), number(remainder.toDouble()))
    }
}

private fun number(value: Double): String =
    NumberFormat
        .getNumberInstance(Locale.getDefault())
        .apply {
            maximumFractionDigits = 3
            isGroupingUsed = false
        }.format(value)
