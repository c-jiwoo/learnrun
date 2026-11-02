package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind

/** 나의 기록 목록 배지와 상세 판정 줄에 보이는 판정. 결과 화면(009)과 같은 값이다(011 FR-034, DEC-011-10). */
enum class RecordVerdict {
    PENDING,
    PASSED,
    FAILED,
}

/**
 * 결과 화면(009 `ResultHeader.verdict`)과 같은 기준으로 기록 탭의 판정을 고른다. 저장된 값만 읽고 다시 판정하지 않는다.
 *
 * - report가 아직 없거나 기록 도전의 004 판정이 대기 중이면 판정 중이다.
 * - 기록 도전은 004 판정 상태, 기록 유지는 009 `report.passed`, 인터벌은 007 `IntervalSummary.passed`를 쓴다.
 * - 측정은 판정 대신 유효·무효와 선택을 보이므로 null이다. 값이 없어도 null이며 다른 값으로 채우지 않는다.
 */
object RecordVerdictRule {
    fun verdict(
        kind: RunKind,
        judgementStatus: JudgementStatus,
        reportPresent: Boolean,
        reportPassed: Boolean?,
        intervalPassed: Boolean?,
    ): RecordVerdict? =
        when {
            kind == RunKind.ASSESSMENT -> null
            !reportPresent || (kind == RunKind.CHALLENGE && judgementStatus == JudgementStatus.PENDING) -> RecordVerdict.PENDING
            kind == RunKind.CHALLENGE -> challenge(judgementStatus)
            kind == RunKind.INTERVAL -> passed(intervalPassed)
            else -> passed(reportPassed)
        }

    private fun challenge(status: JudgementStatus): RecordVerdict? =
        when (status) {
            JudgementStatus.PASSED -> RecordVerdict.PASSED
            JudgementStatus.FAILED -> RecordVerdict.FAILED
            JudgementStatus.PENDING -> RecordVerdict.PENDING
            JudgementStatus.NOT_APPLICABLE -> null
        }

    private fun passed(value: Boolean?): RecordVerdict? =
        when (value) {
            true -> RecordVerdict.PASSED
            false -> RecordVerdict.FAILED
            null -> null
        }
}
