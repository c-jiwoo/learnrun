package com.learnrun.feature.stage.nextgoal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.NextGoalInput
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.roundToLong

/** 다음 목표 정하기 입력 칸의 오류. 입력 칸 아래에 그대로 보여 준다. */
enum class NextGoalInputError {
    // 고정값이 비었거나 숫자가 아니다.
    FIXED_INVALID,

    // 최종 목표가 숫자·시간 모양이 아니다. 비워 두는 것은 오류가 아니다.
    FINAL_INVALID,
}

/** 화면 전체 안내 오류. */
enum class NextGoalError {
    // 고정값·최종 목표가 FR-010 범위(최대 120분·42.195km, 세계 기록보다 느린 기록) 밖이다.
    OUT_OF_RANGE,

    // 다음 목표 대기가 아니다(이미 새 여정을 시작했거나 여정 마지막 단계를 아직 깨지 않았다).
    NOT_AWAITING,

    // 저장·조회 실패. 다시 시도할 수 있다.
    FAILED,
}

/**
 * 다음 목표 정하기 화면 상태. 입력은 글 그대로 두고, 고칠 때마다 [preview]를 다시 받는다.
 * [selectedIntermediate]는 [JourneyPreview.intermediateOptions]의 위치이며, [shownPreview]는 그 중간 목표로 다시 푼 미리보기다.
 */
data class NextGoalUiState(
    val loading: Boolean = true,
    val axis: Axis = Axis.DURATION,
    val fixedText: String = "",
    val finalText: String = "",
    val inputError: NextGoalInputError? = null,
    val preview: JourneyPreview? = null,
    val shownPreview: JourneyPreview? = null,
    val selectedIntermediate: Int? = null,
    val longBreak: Boolean = false,
    val remeasured: Boolean = false,
    val error: NextGoalError? = null,
    val starting: Boolean = false,
    val started: Boolean = false,
) {
    val canStart: Boolean
        get() = shownPreview != null && inputError == null && error == null && !starting && !started && !loading
}

/** 입력 글을 [NextGoalInput]으로 바꾼 결과. */
sealed interface ParsedNextGoal {
    data class Valid(
        val input: NextGoalInput,
    ) : ParsedNextGoal

    data class Invalid(
        val error: NextGoalInputError,
    ) : ParsedNextGoal
}

/**
 * 입력 칸 글을 다음 목표 입력으로 바꾼다. 시간 고정은 고정 시간(분)·최종 목표 거리(km), 거리 고정은 고정 거리(km)·최종 목표 기록
 * ("75:59", "1:05:30" 또는 분)이다. 최종 목표는 비워도 된다(FR-035, 저장소가 추천값을 보여 준다). 범위 검사는 004 규칙이 한다.
 */
fun parseNextGoal(
    axis: Axis,
    fixedText: String,
    finalText: String,
): ParsedNextGoal {
    val fixed =
        when (axis) {
            Axis.DURATION -> parseMinutes(fixedText)?.let { Goal(Axis.DURATION, durationMs = it) }
            Axis.DISTANCE -> parseMeters(fixedText)?.let { Goal(Axis.DISTANCE, distanceMeters = it) }
            else -> null
        } ?: return ParsedNextGoal.Invalid(NextGoalInputError.FIXED_INVALID)
    if (finalText.isBlank()) return ParsedNextGoal.Valid(NextGoalInput(axis, fixed))
    val final =
        when (axis) {
            Axis.DURATION -> parseMeters(finalText)?.let { fixed.copy(distanceMeters = it) }
            else -> parseClock(finalText)?.let { fixed.copy(targetTimeMs = it) }
        } ?: return ParsedNextGoal.Invalid(NextGoalInputError.FINAL_INVALID)
    return ParsedNextGoal.Valid(NextGoalInput(axis, fixed, final))
}

/** 입력 칸에 다시 채울 고정값 글. 시간은 분, 거리는 km다. */
fun fixedText(goal: Goal): String = goal.durationMs?.let { minutesText(it) } ?: goal.distanceMeters?.let { kilometersText(it) }.orEmpty()

/** 입력 칸에 다시 채울 최종 목표 글. 시간 고정은 목표 거리(km), 거리 고정은 목표 기록("75:59")이다. */
fun finalText(goal: Goal?): String =
    when {
        goal == null -> ""
        goal.axis == Axis.DURATION -> goal.distanceMeters?.let { kilometersText(it) }.orEmpty()
        else -> goal.targetTimeMs?.let { clockText(it) }.orEmpty()
    }

private fun parseMinutes(text: String): Long? =
    text
        .trim()
        .toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 }
        ?.multiply(BigDecimal(MINUTE_MS))
        ?.setScale(0, RoundingMode.HALF_UP)
        ?.toLong()

private fun parseMeters(text: String): Double? =
    text
        .trim()
        .toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 }
        ?.multiply(BigDecimal(KILOMETER))
        ?.setScale(0, RoundingMode.HALF_UP)
        ?.toDouble()

/** "75:59"(분:초), "1:05:30"(시:분:초), "76"(분)을 ms로 읽는다. */
private fun parseClock(text: String): Long? {
    val parts = text.trim().split(':')
    if (parts.size == 1) return parseMinutes(parts[0])
    if (parts.size > 3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
    val numbers = parts.map { it.toLong() }
    // 시:분:초의 분·초와 분:초의 초는 60보다 작아야 한다.
    if (numbers.drop(1).any { it >= 60 }) return null
    val seconds = numbers.fold(0L) { total, value -> total * 60 + value }
    return (seconds * SECOND_MS).takeIf { it > 0 }
}

private fun minutesText(milliseconds: Long): String =
    BigDecimal(milliseconds)
        .divide(BigDecimal(MINUTE_MS), 2, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

private fun kilometersText(meters: Double): String =
    BigDecimal(meters.roundToLong())
        .divide(BigDecimal(KILOMETER), 3, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

/** 목표 기록 글. 한 시간이 넘어도 "75:59"처럼 분:초로 쓴다. */
private fun clockText(milliseconds: Long): String {
    val total = milliseconds / SECOND_MS
    return String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60)
}

private const val SECOND_MS = 1_000L
private const val MINUTE_MS = 60_000L
private const val KILOMETER = 1_000L
