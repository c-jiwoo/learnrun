package com.learnrun.feature.records

import androidx.annotation.StringRes
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordVerdict
import java.util.Locale
import kotlin.math.roundToLong

internal fun distanceText(meters: Double?): String = meters?.let { String.format(Locale.KOREA, "%.2f km", it / 1_000) } ?: "측정 안 됨"

internal fun durationText(ms: Long?): String =
    ms?.let {
        val seconds = it / 1_000
        if (seconds >= 3_600) {
            String.format(Locale.KOREA, "%d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
        } else {
            String.format(Locale.KOREA, "%d:%02d", seconds / 60, seconds % 60)
        }
    } ?: "측정 안 됨"

internal fun paceText(seconds: Double?): String = seconds?.let { "${durationText(it.roundToLong() * 1_000)}/km" } ?: "측정 안 됨"

internal fun kindText(kind: RunKind): String =
    when (kind) {
        RunKind.ASSESSMENT -> "측정"
        RunKind.MAINTENANCE -> "기록 유지"
        RunKind.CHALLENGE -> "기록 도전"
        RunKind.INTERVAL -> "인터벌"
    }

/** 004 판정 상태의 화면 문구. 기록 도전이 아니어서 판정이 없는(`NOT_APPLICABLE`) 경우는 null이다. */
@StringRes
internal fun judgementTextRes(status: JudgementStatus): Int? =
    when (status) {
        JudgementStatus.PENDING -> R.string.record_verdict_pending
        JudgementStatus.PASSED -> R.string.record_verdict_passed
        JudgementStatus.FAILED -> R.string.record_verdict_failed
        JudgementStatus.NOT_APPLICABLE -> null
    }

/**
 * 004 승급 반영 결과의 승급 줄 문구(DEC-011-10). 상세와 성장세가 같이 쓴다.
 * 기록 도전은 승급함·승급 안 함, 그 밖의 run이나 004 판정이 `NOT_APPLICABLE`인 기록 도전은 승급 대상 아님이다.
 * 기록 도전의 004 판정이 대기 중이면 승급 여부가 정해지지 않았으므로 null이다.
 */
@StringRes
internal fun promotionTextRes(
    kind: RunKind,
    status: JudgementStatus,
    promotionApplied: Boolean,
): Int? =
    when {
        kind != RunKind.CHALLENGE || status == JudgementStatus.NOT_APPLICABLE -> R.string.record_promotion_not_applicable
        status == JudgementStatus.PENDING -> null
        promotionApplied -> R.string.record_promotion_applied
        else -> R.string.record_promotion_not_applied
    }

@StringRes
internal fun verdictTextRes(verdict: RecordVerdict): Int =
    when (verdict) {
        RecordVerdict.PASSED -> R.string.record_verdict_passed
        RecordVerdict.FAILED -> R.string.record_verdict_failed
        RecordVerdict.PENDING -> R.string.record_verdict_pending
    }

internal fun verdictTone(verdict: RecordVerdict): LearnRunStatusPillTone =
    when (verdict) {
        RecordVerdict.PASSED -> LearnRunStatusPillTone.BLUE
        RecordVerdict.FAILED -> LearnRunStatusPillTone.GRAY
        RecordVerdict.PENDING -> LearnRunStatusPillTone.AMBER
    }

internal fun goalText(goal: Goal?): String =
    when (goal?.axis) {
        Axis.DURATION -> durationText(goal.durationMs)
        Axis.DISTANCE -> distanceText(goal.distanceMeters)
        Axis.RECORD -> "${distanceText(goal.distanceMeters)} · ${durationText(goal.targetTimeMs)}"
        Axis.WEIGHT -> "이전 체중 목표"
        null -> "정보 없음"
    }

internal fun assessmentText(assessment: RecordAssessment): String {
    val type = if (assessment.type == MeasurementType.FIRST) "첫 측정" else "재측정"
    val validity = if (assessment.valid) "유효" else "무효 · ${assessment.invalidReason ?: "사유 정보 없음"}"
    val choice =
        when (assessment.ladderChoice) {
            LadderChoice.DEFAULT -> "기본으로 시작"
            LadderChoice.EASIER -> "조금 쉽게"
            LadderChoice.KEEP -> "지금 스테이지 유지"
            null -> if (assessment.valid) "선택 전" else null
        }
    return listOfNotNull(type, validity, choice).joinToString(" · ")
}
