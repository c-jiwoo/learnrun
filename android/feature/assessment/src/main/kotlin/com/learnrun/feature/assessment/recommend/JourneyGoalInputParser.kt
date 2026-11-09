package com.learnrun.feature.assessment.recommend

import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalUnit
import kotlin.math.roundToLong

/** 여정 목표 직접 입력이 받을 수 없는 이유. */
enum class JourneyGoalInputError {
    // 숫자로 읽을 수 없다("." 하나 등).
    NOT_A_NUMBER,

    // 004 [JourneyGoalRange] 밖이다.
    OUT_OF_RANGE,
}

/**
 * 여정 목표 직접 입력 글을 [JourneyGoalRange] 모양의 [Goal]로 바꾼다(004 FR-010, 003 FR-024).
 * 기록·시간은 분 정수(→ ms), 거리는 소수 첫째 자리 km(→ m)다. 범위 검사는 여기서 하고, 최종 검사는 저장소의 004 `selectJourneyGoal`이 한다.
 */
internal object JourneyGoalInputParser {
    sealed interface Result {
        data object Empty : Result

        data class Valid(
            val goal: Goal,
        ) : Result

        data class Invalid(
            val error: JourneyGoalInputError,
        ) : Result
    }

    fun parse(
        text: String,
        range: JourneyGoalRange,
    ): Result {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Result.Empty
        val goal =
            when (range.unit) {
                JourneyGoalUnit.MINUTE -> {
                    val minutes = trimmed.toLongOrNull() ?: return Result.Invalid(JourneyGoalInputError.NOT_A_NUMBER)
                    range.withValue(minutes * MS_PER_MINUTE.toDouble())
                }

                JourneyGoalUnit.TENTH_KM -> {
                    val km = trimmed.toDoubleOrNull() ?: return Result.Invalid(JourneyGoalInputError.NOT_A_NUMBER)
                    range.withValue((km * TENTHS_PER_KM).roundToLong() * METERS_PER_TENTH)
                }
            }
        val value = range.valueOf(goal) ?: return Result.Invalid(JourneyGoalInputError.NOT_A_NUMBER)
        val easiest = range.valueOf(range.easiest) ?: return Result.Invalid(JourneyGoalInputError.OUT_OF_RANGE)
        val hardest = range.valueOf(range.hardest) ?: return Result.Invalid(JourneyGoalInputError.OUT_OF_RANGE)
        val low = minOf(easiest, hardest) - EPSILON
        val high = maxOf(easiest, hardest) + EPSILON
        return if (value in low..high) Result.Valid(goal) else Result.Invalid(JourneyGoalInputError.OUT_OF_RANGE)
    }

    /** 범위 안내에 쓰는 두 끝 값 글(작은 값, 큰 값). 분은 정수, km는 소수 첫째 자리이고 .0은 뺀다("4.1", "5"). */
    fun bounds(range: JourneyGoalRange): Pair<String, String>? {
        val easiest = range.valueOf(range.easiest) ?: return null
        val hardest = range.valueOf(range.hardest) ?: return null
        return display(minOf(easiest, hardest), range.unit) to display(maxOf(easiest, hardest), range.unit)
    }

    private fun display(
        value: Double,
        unit: JourneyGoalUnit,
    ): String =
        when (unit) {
            JourneyGoalUnit.MINUTE -> {
                (value / MS_PER_MINUTE).roundToLong().toString()
            }

            JourneyGoalUnit.TENTH_KM -> {
                val tenths = (value / METERS_PER_TENTH).roundToLong()
                if (tenths % TENTHS_PER_KM.toLong() == 0L) {
                    (tenths / TENTHS_PER_KM.toLong()).toString()
                } else {
                    "${tenths / TENTHS_PER_KM.toLong()}.${tenths % TENTHS_PER_KM.toLong()}"
                }
            }
        }

    // 범위 모양에서 입력 단위 값. 줄이기는 목표 기록, 시간 버티기는 시간, 늘리기·거리 버티기는 거리다.
    private fun JourneyGoalRange.valueOf(goal: Goal): Double? =
        when (unit) {
            JourneyGoalUnit.MINUTE -> (goal.targetTimeMs ?: goal.durationMs)?.toDouble()
            JourneyGoalUnit.TENTH_KM -> goal.distanceMeters
        }

    // 쉬운 끝 값 모양(고정값 포함)에 입력 값만 바꿔 넣는다.
    private fun JourneyGoalRange.withValue(value: Double): Goal =
        when (unit) {
            JourneyGoalUnit.MINUTE -> {
                if (easiest.targetTimeMs != null) easiest.copy(targetTimeMs = value.toLong()) else easiest.copy(durationMs = value.toLong())
            }

            JourneyGoalUnit.TENTH_KM -> {
                easiest.copy(distanceMeters = value)
            }
        }

    private const val MS_PER_MINUTE = 60_000L
    private const val TENTHS_PER_KM = 10.0
    private const val METERS_PER_TENTH = 100.0
    private const val EPSILON = 1e-6
}
