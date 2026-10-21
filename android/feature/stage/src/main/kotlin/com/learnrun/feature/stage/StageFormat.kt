package com.learnrun.feature.stage

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.theme.WhiteGlassStyle
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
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
            RunSlotKind.INTERVAL -> R.string.stage_kind_interval
        },
    )

@Composable
internal fun stageGoalText(goal: Goal): String =
    when (goal.axis) {
        Axis.DURATION -> {
            durationText(requireNotNull(goal.durationMs))
        }

        Axis.DISTANCE -> {
            distanceText(requireNotNull(goal.distanceMeters))
        }

        Axis.RECORD -> {
            stringResource(
                R.string.stage_goal_record,
                distanceText(requireNotNull(goal.distanceMeters)),
                durationText(requireNotNull(goal.targetTimeMs)),
            )
        }

        Axis.WEIGHT -> {
            error("체중 목표는 스테이지 목표가 아니다")
        }
    }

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
private fun distanceText(meters: Double): String = stringResource(R.string.stage_goal_kilometers, number(meters / 1_000))

@Composable
private fun durationText(milliseconds: Long): String {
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
