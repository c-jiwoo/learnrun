package com.learnrun.feature.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.records.RecordAssessment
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

internal fun judgementText(status: JudgementStatus): String =
    when (status) {
        JudgementStatus.PENDING -> "판정 중"
        JudgementStatus.PASSED -> "통과"
        JudgementStatus.FAILED -> "미통과"
        JudgementStatus.NOT_APPLICABLE -> "판정 대상 아님"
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
