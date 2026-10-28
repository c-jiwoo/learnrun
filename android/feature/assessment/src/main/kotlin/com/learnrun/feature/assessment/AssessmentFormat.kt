package com.learnrun.feature.assessment

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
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
