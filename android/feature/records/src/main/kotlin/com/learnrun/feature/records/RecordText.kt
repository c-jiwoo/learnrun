package com.learnrun.feature.records

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunStatusPillTone
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordVerdict
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

private val recordStartedAtFormat = DateTimeFormatter.ofPattern("M월 d일 EEEE · a h:mm", Locale.KOREAN)

/** 러닝을 시작한 당시 시간대의 날짜와 시각. 목록과 상세에서 같은 기준으로 표시한다. */
internal fun recordStartedAtText(
    startedAt: Instant,
    zoneId: ZoneId,
): String = recordStartedAtFormat.format(startedAt.atZone(zoneId))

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

/** 최근 러닝 목록 항목 앞의 색 아이콘 키(DEC-011-14). 설정 그룹 머리와 같은 `SettingsKey` 톤을 쓴다. */
internal enum class RecordIcon(
    @DrawableRes val icon: Int,
    val tone: SettingsKeyTone,
) {
    ASSESSMENT(DesignR.drawable.ic_lucide_timer, SettingsKeyTone.CYAN),
    PROMOTED(DesignR.drawable.ic_lucide_arrow_up, SettingsKeyTone.PRIMARY),
    PASSED(DesignR.drawable.ic_lucide_check, SettingsKeyTone.GREEN),
    FAILED(DesignR.drawable.ic_lucide_x, SettingsKeyTone.ORANGE),
    PENDING(DesignR.drawable.ic_lucide_clock, SettingsKeyTone.SLATE),
    NONE(DesignR.drawable.ic_lucide_person_running, SettingsKeyTone.SLATE),
}

/**
 * 목록 항목의 아이콘을 종류·판정·승급으로 고른다. 측정 → 승급(004 승급이 반영된 기록 도전) → 저장된 판정 순이고,
 * 판정이 없는 기록(기록 도전인데 004 판정이 `NOT_APPLICABLE`)은 달리기 아이콘이다. 저장된 값만 읽고 다시 판정하지 않는다.
 */
internal fun recordIcon(
    kind: RunKind,
    verdict: RecordVerdict?,
    promoted: Boolean,
): RecordIcon =
    when {
        kind == RunKind.ASSESSMENT -> RecordIcon.ASSESSMENT
        kind == RunKind.CHALLENGE && promoted -> RecordIcon.PROMOTED
        verdict == RecordVerdict.PASSED -> RecordIcon.PASSED
        verdict == RecordVerdict.FAILED -> RecordIcon.FAILED
        verdict == RecordVerdict.PENDING -> RecordIcon.PENDING
        else -> RecordIcon.NONE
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
    val validity = if (assessment.valid) "유효" else "무효 · ${invalidReasonText(assessment.invalidReason)}"
    val choice =
        when (assessment.ladderChoice) {
            LadderChoice.DEFAULT -> "기본으로 시작"
            LadderChoice.EASIER -> "조금 쉽게"
            LadderChoice.KEEP -> "지금 스테이지 유지"
            null -> if (assessment.valid) "선택 전" else null
        }
    return listOfNotNull(type, validity, choice).joinToString(" · ")
}

/**
 * 003 무효 사유 코드(001 MeasurementResult.invalidReason)를 사용자 말로 바꾼다. 코드를 그대로 보이지 않는다.
 * 003 코드가 아닌 값(001 샘플의 `APP_EXIT` 등)은 원인을 잘못 말하지 않게 "기타 사유"로, 값이 없으면 "사유 정보 없음"으로 보인다.
 */
internal fun invalidReasonText(code: String?): String {
    if (code == null) return "사유 정보 없음"
    return when (InvalidReason.parse(code)) {
        InvalidReason.PERMISSION_REVOKED -> "위치 권한 꺼짐"
        InvalidReason.POOR_GPS -> "GPS 신호 약함"
        InvalidReason.SHORT_MOVING_TIME -> "달린 시간 ${thresholdText(AssessmentRules.MIN_MOVING_MS)} 미만"
        InvalidReason.SHORT_DISTANCE -> "달린 거리 ${AssessmentRules.MIN_DISTANCE_METERS.roundToLong()}m 미만"
        null -> "기타 사유"
    }
}

/** 기준 시간이 분으로 나누어떨어지면 "10분", 아니면 버림 없이 "90초"로 보인다. */
private fun thresholdText(ms: Long): String = if (ms % 60_000 == 0L) "${ms / 60_000}분" else "${ms / 1_000}초"

@StringRes
internal fun journeyKindTextRes(kind: JourneyKind): Int =
    when (kind) {
        JourneyKind.EXTEND -> R.string.record_journey_extend
        JourneyKind.REDUCE -> R.string.record_journey_reduce
        JourneyKind.HOLD -> R.string.record_journey_hold
    }

/**
 * 스테이지 번호 문구. 1.6.0 run은 "늘리기 여정 스테이지 3"처럼 여정 종류를 붙이고, 여정이 없는 1.6.0 전 run은
 * 지금 문구("스테이지 3") 그대로 둔다. 여정마다 번호가 1부터라 번호를 이어 붙이지 않는다(FR-014).
 */
@Composable
internal fun journeyStageText(
    journeyKind: JourneyKind?,
    stage: Int,
): String =
    if (journeyKind == null) {
        stringResource(R.string.record_stage_number, stage)
    } else {
        stringResource(R.string.record_journey_stage_number, stringResource(journeyKindTextRes(journeyKind)), stage)
    }

/** 고정 시간 문구("30분"). 고정 시간을 모르면 "고정 시간"으로 둔다. 상세와 성장세가 같이 쓴다. */
@Composable
internal fun fixedDurationText(durationMs: Long?): String =
    durationMs?.let { stringResource(R.string.record_minutes, (it / MS_PER_MINUTE).toInt()) }
        ?: stringResource(R.string.record_fixed_duration_unknown)

private const val MS_PER_MINUTE = 60_000L
