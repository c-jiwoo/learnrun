package com.learnrun.feature.assessment

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

// 003 화면의 거리·시간 표시. 숫자 형식은 Locale.ROOT로 고정한다.
internal object AssessmentFormat {
    /** 달리는 중 거리. 항상 km 소수 둘째 자리(1.20km). */
    fun kilometers(meters: Double): String = "%.2fkm".format(Locale.ROOT, meters / 1_000)

    /** 단위를 따로 작게 붙일 때의 km 숫자(2.58). */
    fun kilometerNumber(meters: Double): String = "%.2f".format(Locale.ROOT, meters / 1_000)

    /** 목표 거리. 1km 미만은 m, 이상은 끝자리 0을 뗀 km(5km, 2.4km, 1.92km). */
    fun goalDistance(meters: Double): String {
        if (meters < 1_000) return "${meters.toLong()}m"
        val km = BigDecimal(meters / 1_000).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return "${km.toPlainString()}km"
    }
}

/** 여정 종류 이름(늘리기·줄이기·버티기). 004 홈과 같은 말을 쓴다. */
@Composable
internal fun journeyKindText(kind: JourneyKind): String =
    stringResource(
        when (kind) {
            JourneyKind.EXTEND -> R.string.assessment_journey_kind_extend
            JourneyKind.REDUCE -> R.string.assessment_journey_kind_reduce
            JourneyKind.HOLD -> R.string.assessment_journey_kind_hold
        },
    )

/**
 * 여정 단계 목표 글. 004 홈과 같이 늘리기 "30분 동안 3.97km", 줄이기 "10km 75분 59초", 버티기 "쉬지 않고 9분"으로 쓴다.
 * 값이 하나뿐이면(고정값·최종 목표) 그 값만 쓴다.
 */
@Composable
internal fun journeyGoalText(
    goal: Goal,
    kind: JourneyKind,
): String {
    val duration = goal.durationMs
    val distance = goal.distanceMeters
    val record = goal.targetTimeMs
    return when {
        kind == JourneyKind.HOLD -> {
            stringResource(
                R.string.assessment_journey_goal_hold,
                duration?.let { durationText(it) } ?: AssessmentFormat.goalDistance(distance ?: 0.0),
            )
        }

        duration != null && distance != null -> {
            stringResource(R.string.assessment_journey_goal_extend, durationText(duration), AssessmentFormat.goalDistance(distance))
        }

        distance != null && record != null -> {
            stringResource(R.string.assessment_journey_goal_reduce, AssessmentFormat.goalDistance(distance), durationText(record))
        }

        else -> {
            goalText(goal)
        }
    }
}

/** 12분, 30초, 28분 30초. 1초 미만은 버린다. */
@Composable
internal fun durationText(ms: Long): String {
    val totalSeconds = (ms / 1_000).coerceAtLeast(0)
    val minutes = (totalSeconds / 60).toInt()
    val seconds = (totalSeconds % 60).toInt()
    return when {
        minutes == 0 -> stringResource(R.string.assessment_seconds, seconds)
        seconds == 0 -> stringResource(R.string.assessment_minutes, minutes)
        else -> stringResource(R.string.assessment_minutes_seconds, minutes, seconds)
    }
}

/** 목표 값 한 줄. 축에 맞는 값만 쓴다. */
@Composable
internal fun goalText(goal: Goal): String =
    when (goal.axis) {
        Axis.DURATION -> {
            durationText(goal.durationMs ?: 0)
        }

        Axis.DISTANCE, Axis.WEIGHT -> {
            AssessmentFormat.goalDistance(goal.distanceMeters ?: 0.0)
        }

        Axis.RECORD -> {
            val distance = AssessmentFormat.goalDistance(goal.distanceMeters ?: 0.0)
            goal.targetTimeMs?.let { "$distance ${durationText(it)}" } ?: distance
        }
    }
