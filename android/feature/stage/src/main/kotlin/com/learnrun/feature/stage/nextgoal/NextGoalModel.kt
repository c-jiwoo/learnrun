package com.learnrun.feature.stage.nextgoal

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalUnit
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

/** 여정 목표 직접 입력 칸의 오류(004 FR-010). 입력 칸 아래에 보여 주고, 있으면 "시작"을 막는다. */
enum class NextGoalDirectError {
    // 숫자가 아니다(km 칸에 "."만 넣은 경우 등).
    INVALID,

    // 닿을 수 있는 범위 밖이거나 입력 단위(분·0.1km)에 맞지 않는다.
    OUT_OF_RANGE,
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
 * [selectedIntermediate]는 [JourneyPreview.intermediateOptions]의 위치이며, [shownPreview]는 고른 여정 목표로 다시 푼 미리보기다.
 * [directText]에 유효한 여정 목표를 넣으면 [selectedIntermediate]는 -1이고 [shownPreview]는 그 값으로 푼 미리보기다.
 * [finishedKind]는 지금 끝낸 여정 종류이며, 늘리기·줄이기면 최종 목표를 이룬 것이다(FR-039, 2026-11-09).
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
    val directText: String = "",
    val directError: NextGoalDirectError? = null,
    val finishedKind: JourneyKind? = null,
    val longBreak: Boolean = false,
    val remeasured: Boolean = false,
    val error: NextGoalError? = null,
    val starting: Boolean = false,
    val started: Boolean = false,
) {
    val canStart: Boolean
        get() =
            shownPreview != null && inputError == null && directError == null && error == null && !starting && !started && !loading

    /** 늘리기·줄이기 여정을 끝까지 깨서 최종 목표를 이뤘는지. 여정 목표 선택 제목을 "목표를 이뤘어요!"로 바꾼다. */
    val goalAchieved: Boolean
        get() = finishedKind == JourneyKind.EXTEND || finishedKind == JourneyKind.REDUCE
}

/**
 * 직접 입력 글을 [range]와 같은 모양의 여정 목표로 바꾼다(004 FR-010). 기록·시간은 분 정수, 거리는 0.1km 단위다.
 * 숫자가 아니거나 0 이하, 단위에 맞지 않으면 null이다. 범위 검사는 `JourneyRules.selectJourneyGoal`이 한다.
 */
fun parseDirectGoal(
    range: JourneyGoalRange,
    text: String,
): Goal? {
    val number = text.trim().toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return null
    val shape = range.hardest
    return when (range.unit) {
        JourneyGoalUnit.MINUTE -> {
            val minutes = number.takeIf { it.stripTrailingZeros().scale() <= 0 } ?: return null
            val milliseconds = minutes.multiply(BigDecimal(MINUTE_MS)).toLong()
            // 줄이기는 목표 기록, 시간 버티기는 시간이다.
            if (shape.targetTimeMs != null) shape.copy(targetTimeMs = milliseconds) else shape.copy(durationMs = milliseconds)
        }

        JourneyGoalUnit.TENTH_KM -> {
            val kilometers = number.takeIf { it.stripTrailingZeros().scale() <= 1 } ?: return null
            shape.copy(distanceMeters = kilometers.multiply(BigDecimal(KILOMETER)).toDouble())
        }
    }
}

/** 직접 입력 범위 안내에 쓸 쉬운 쪽·어려운 쪽 값 글. 작은 수부터 큰 수 순서다(분 또는 km 숫자만). */
fun directRangeTexts(range: JourneyGoalRange): Pair<String, String> {
    val values =
        listOf(range.easiest, range.hardest).map { goal ->
            when (range.unit) {
                JourneyGoalUnit.MINUTE -> (goal.targetTimeMs ?: goal.durationMs ?: 0L).toDouble()
                JourneyGoalUnit.TENTH_KM -> goal.distanceMeters ?: 0.0
            }
        }
    val texts =
        values.sorted().map { value ->
            when (range.unit) {
                JourneyGoalUnit.MINUTE -> minutesText(value.roundToLong())
                JourneyGoalUnit.TENTH_KM -> kilometersText(value)
            }
        }
    return texts[0] to texts[1]
}

/**
 * 넣은 최종 목표가 이번 여정 30단계로 닿지 않아 후보가 더 쉬운 값으로 바뀌었는지(늘리기·줄이기만).
 * 닿으면 후보가 넣은 값 그대로이고, 1단계보다 쉬운 값을 넣었을 때도 닿기 어렵다고 하지 않는다.
 */
fun finalTargetUnreachable(preview: JourneyPreview): Boolean {
    val final = preview.finalTarget ?: return false
    val candidate = preview.defaultIntermediate ?: return false
    if (final == candidate) return false
    return when (preview.kind) {
        JourneyKind.EXTEND -> (final.distanceMeters ?: return false) > (candidate.distanceMeters ?: return false)
        JourneyKind.REDUCE -> (final.targetTimeMs ?: return false) < (candidate.targetTimeMs ?: return false)
        JourneyKind.HOLD -> false
    }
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
