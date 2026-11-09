package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class WeightSource {
    PROFILE,
    DEFAULT,
}

/**
 * 달리기 시작 조건(data-model 6절, FR-025). 시작 장치가 처음 저장한 뒤 바꾸지 않는다.
 * localDate·belongingWeek는 시작 당시 zoneId로 고정하며 시간대가 바뀌어도 다시 계산하지 않는다.
 */
data class RunStartSnapshot(
    val runId: Id,
    val axis: Axis,
    val targetDistanceMeters: Double?,
    val ladderId: Id?,
    val currentStageNumber: Int?,
    val selectedStageNumber: Int?,
    val challengeStageNumber: Int?,
    val challengeGoal: Goal?,
    val targetPace: PaceRange?,
    val zoneId: ZoneId,
    val localDate: LocalDate,
    val belongingWeek: LocalDate,
    val weightKg: Double,
    val weightSource: WeightSource,
    val aiConsentId: Id?,
    val trainingConsentId: Id?,
    // prepareStart → RunRepository.start 사이에서만 쓰고 저장·전송 전 제거한다.
    val preparedGoalSnapshot: GoalSnapshot? = null,
    val journeyId: Id? = null,
    val journeyKind: JourneyKind? = null,
    // 이전 run은 null. 새 계약인지 판단하고 011 성장 계열을 구분하는 시작 당시 규칙 버전이다.
    val stageRuleVersion: String? = null,
) {
    val startWeight: StartWeight get() = StartWeight(runId, weightKg, weightSource)

    fun validate(): DomainResult<RunStartSnapshot> =
        validated {
            number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
            if (axis == Axis.RECORD) required(targetDistanceMeters, "targetDistanceMeters")
            check((journeyId == null) == (journeyKind == null), "journeyKind", ValidationCodes.MISMATCH)
            stageRuleVersion?.let { check(it.isNotBlank(), "stageRuleVersion", ValidationCodes.INVALID_FORMAT) }
            if (journeyId != null) {
                check(journeyKind?.accepts(axis) == true, "axis", ValidationCodes.MISMATCH)
                required(stageRuleVersion, "stageRuleVersion")
                if (axis == Axis.DISTANCE) required(targetDistanceMeters, "targetDistanceMeters")
                inRange(currentStageNumber, 1..Journey.MAX_STAGE_COUNT, "currentStageNumber")
                inRange(selectedStageNumber, 1..Journey.MAX_STAGE_COUNT, "selectedStageNumber")
                inRange(challengeStageNumber, 1..Journey.MAX_STAGE_COUNT, "challengeStageNumber")
            }
            atLeast(currentStageNumber, 1, "currentStageNumber")
            atLeast(selectedStageNumber, 1, "selectedStageNumber")
            atLeast(challengeStageNumber, 1, "challengeStageNumber")
            challengeGoal?.let {
                nested("challengeGoal", it.validate())
                check(it.axis == axis, "challengeGoal.axis", ValidationCodes.MISMATCH)
            }
            targetPace?.let { nested("targetPace", it.validate()) }
            check(belongingWeek == RunCalendar.belongingWeekOf(localDate), "belongingWeek", ValidationCodes.MISMATCH)
            number(weightKg, "weightKg", exclusiveMin = 0.0)
        }

    /** [startedAt]을 저장된 zoneId로 바꾼 날짜가 localDate와 같은지까지 본다. */
    fun validateAgainst(startedAt: Instant): DomainResult<RunStartSnapshot> =
        validate().flatMap {
            if (RunCalendar.localDateOf(startedAt, zoneId) == localDate) {
                DomainResult.Success(it)
            } else {
                validationFailure(ValidationCodes.MISMATCH, "localDate")
            }
        }

    companion object {
        /** 체중 미입력 시 기본값(data-model 6절). */
        const val DEFAULT_WEIGHT_KG = 65.0
    }
}

/** 칼로리 계산에 쓰는 시작 당시 체중과 출처. 프로필이 바뀌어도 다시 계산하지 않는다. */
data class StartWeight(
    val runId: Id,
    val weightKg: Double,
    val weightSource: WeightSource,
)

enum class JudgementStatus {
    PENDING,
    PASSED,
    FAILED,
    NOT_APPLICABLE,
}

/**
 * 판정 영역(data-model 6절, openapi Judgement). 004가 쓴다.
 * PENDING → PASSED/FAILED/NOT_APPLICABLE 한 번, promotionApplied는 false → true 한 번.
 */
data class Judgement(
    val status: JudgementStatus,
    val finalizedAt: Instant?,
    val promotionApplied: Boolean,
    // 스테이지 달리기 인정 여부. 미확정이면 null(data-model 5절).
    val stageRunRecognized: Boolean?,
) {
    fun validate(): DomainResult<Judgement> =
        validated {
            if (status == JudgementStatus.PENDING) absent(finalizedAt, "finalizedAt") else required(finalizedAt, "finalizedAt")
            if (promotionApplied) check(status == JudgementStatus.PASSED, "promotionApplied", ValidationCodes.NOT_ALLOWED)
        }

    fun finalize(
        status: JudgementStatus,
        at: Instant,
    ): DomainResult<Judgement> =
        if (this.status == JudgementStatus.PENDING && status != JudgementStatus.PENDING) {
            DomainResult.Success(copy(status = status, finalizedAt = at))
        } else {
            validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }

    /** 승급 반영. 도전 run인지는 [RunRecord.validate]가 본다. */
    fun applyPromotion(): DomainResult<Judgement> =
        if (status == JudgementStatus.PASSED && !promotionApplied) {
            DomainResult.Success(copy(promotionApplied = true))
        } else {
            validationFailure(ValidationCodes.INVALID_TRANSITION, "promotionApplied")
        }

    companion object {
        fun initial(): Judgement = Judgement(JudgementStatus.PENDING, null, promotionApplied = false, stageRunRecognized = null)
    }
}
