package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.StageRuleConfig
import java.time.Instant

enum class LadderSource {
    FIRST_ASSESSMENT,
    REASSESSMENT,
    GOAL_CHANGE,
}

/** 사다리 생성 입력의 소유자·예약·근거 기록. 식별자 생성과 기록 조회는 호출 측에서 맡는다. */
data class LadderBasis(
    val userId: Id,
    val ladderReservationId: Id? = null,
    val goalChangeReservationId: Id? = null,
    val basisRunId: Id? = null,
    val basisMeasurementId: Id? = null,
    val profileChangeId: Id? = null,
) {
    fun validate(source: LadderSource): DomainResult<LadderBasis> =
        validated {
            when (source) {
                LadderSource.FIRST_ASSESSMENT, LadderSource.REASSESSMENT -> {
                    required(ladderReservationId, "ladderReservationId")
                    required(basisMeasurementId, "basisMeasurementId")
                    absent(goalChangeReservationId, "goalChangeReservationId")
                    absent(profileChangeId, "profileChangeId")
                }

                LadderSource.GOAL_CHANGE -> {
                    check((goalChangeReservationId == null) != (profileChangeId == null), "profileChangeId", ValidationCodes.MISMATCH)
                    required(basisRunId, "basisRunId")
                    absent(ladderReservationId, "ladderReservationId")
                }
            }
        }
}

/**
 * 004 data-model §1의 불변 사다리 머리 정보. 단계별 목표 목록은 저장하지 않는다.
 * 기존 도메인과 같이 Axis를 쓰되 WEIGHT는 허용하지 않는다.
 * 서버 메타데이터(revision·updatedAt)는 저장 계층에서 받은 값을 보존한다.
 */
data class StageLadder(
    val id: Id,
    val userId: Id,
    val axis: Axis,
    val targetDistanceMeters: Double?,
    val source: LadderSource,
    val ladderReservationId: Id?,
    val goalChangeReservationId: Id?,
    val basisRunId: Id?,
    val basisMeasurementId: Id?,
    val firstStageNumber: Int,
    val firstStageGoal: Goal,
    val firstPaceRange: PaceRange,
    val maxStageNumber: Int,
    val ruleVersion: String,
    val createdAt: Instant,
    val appliedAt: Instant,
    val revision: Long,
    val updatedAt: Instant,
    val profileChangeId: Id? = null,
    val appliedProfileGoal: AppliedProfileGoal? = null,
) {
    val basis: LadderBasis
        get() = LadderBasis(userId, ladderReservationId, goalChangeReservationId, basisRunId, basisMeasurementId, profileChangeId)

    fun validate(): DomainResult<StageLadder> =
        validated {
            nested("basis", basis.validate(source))
            appliedProfileGoal?.let {
                nested("appliedProfileGoal", it.validate())
                check(it.axis == axis, "appliedProfileGoal.axis", ValidationCodes.MISMATCH)
            }
            atLeast(firstStageNumber, 1, "firstStageNumber")
            if (source == LadderSource.FIRST_ASSESSMENT) {
                check(firstStageNumber == 1, "firstStageNumber", ValidationCodes.MISMATCH)
            }
            check(maxStageNumber >= firstStageNumber, "maxStageNumber", ValidationCodes.OUT_OF_RANGE)
            check(
                maxStageNumber.toLong() - firstStageNumber < StageRuleConfig.DEFAULT.maxStagesPerLadder,
                "maxStageNumber",
                ValidationCodes.OUT_OF_RANGE,
            )
            nested("firstStageGoal", firstStageGoal.validateStageGoal())
            check(firstStageGoal.axis == axis, "firstStageGoal.axis", ValidationCodes.MISMATCH)
            if (axis == Axis.RECORD) {
                required(targetDistanceMeters, "targetDistanceMeters")
                number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
                check(firstStageGoal.distanceMeters == targetDistanceMeters, "targetDistanceMeters", ValidationCodes.MISMATCH)
            } else {
                absent(targetDistanceMeters, "targetDistanceMeters")
            }
            nested("firstPaceRange", firstPaceRange.validate())
            check(ruleVersion.isNotBlank(), "ruleVersion", ValidationCodes.REQUIRED)
            notBefore(createdAt, appliedAt, "appliedAt")
            atLeast(revision, 0, "revision")
        }
}

/** n단계 계산 결과. 최고 단계에는 도전 목표가 없으며 저장하지 않는다(004 data-model §1). */
data class LadderStep(
    val stageNumber: Int,
    val maintenanceGoal: Goal,
    val challengeGoal: Goal?,
    val paceRange: PaceRange,
    val isMaxStage: Boolean,
) {
    fun validate(): DomainResult<LadderStep> =
        validated {
            atLeast(stageNumber, 1, "stageNumber")
            nested("maintenanceGoal", maintenanceGoal.validateStageGoal())
            nested("paceRange", paceRange.validate())
            check(isMaxStage == (challengeGoal == null), "challengeGoal", ValidationCodes.MISMATCH)
            challengeGoal?.let {
                nested("challengeGoal", it.validateStageGoal())
                check(it.axis == maintenanceGoal.axis, "challengeGoal.axis", ValidationCodes.MISMATCH)
                if (maintenanceGoal.axis == Axis.RECORD) {
                    check(it.distanceMeters == maintenanceGoal.distanceMeters, "challengeGoal.distanceMeters", ValidationCodes.MISMATCH)
                }
            }
        }
}

/** 공통 Goal보다 좁은 스테이지 목표 제약. 범위 자르기·증가분 계산은 계산기가 맡는다. */
private fun Goal.validateStageGoal(): DomainResult<Goal> =
    validate().flatMap {
        validated {
            val config = StageRuleConfig.DEFAULT
            when (axis) {
                Axis.DURATION -> {
                    check(
                        durationMs != null && durationMs in config.minDurationMs..config.maxDurationMs,
                        "durationMs",
                        ValidationCodes.OUT_OF_RANGE,
                    )
                }

                Axis.DISTANCE -> {
                    number(distanceMeters, "distanceMeters", range = config.minDistanceMeters..config.maxDistanceMeters)
                }

                Axis.RECORD -> {
                    required(targetTimeMs, "targetTimeMs")
                    atLeast(targetTimeMs, config.minRecordMs, "targetTimeMs")
                }

                Axis.WEIGHT -> {
                    check(false, "axis", ValidationCodes.NOT_ALLOWED)
                }
            }
        }
    }
