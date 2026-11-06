package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.common.Checks
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.StageRuleConfig
import java.time.Instant

enum class LadderSource {
    FIRST_ASSESSMENT,
    REASSESSMENT,
    GOAL_CHANGE,

    // 마지막 단계를 깬 뒤 다음 목표를 정했을 때(FR-039). stage-2.0.0부터 쓴다.
    NEXT_JOURNEY,

    // stage-1.x 사다리만 있던 계정을 마지막 적용 측정으로 다시 시작할 때(FR-043). stage-2.0.0부터 쓴다.
    LEGACY_RESET,
}

/** 첫 여정 규칙 버전. 이보다 낮은 `stage-1.x` 사다리는 이전 규칙으로 읽기만 한다. */
const val JOURNEY_RULE_MAJOR_VERSION = 2

/** `stage-2.0.0` 이상이면 여정 규칙으로 본다. 형식이 다른 버전은 이전 규칙 사다리로 둔다. */
fun isJourneyRuleVersion(ruleVersion: String): Boolean =
    ruleVersion
        .removePrefix("stage-")
        .substringBefore('.')
        .toIntOrNull()
        ?.let { it >= JOURNEY_RULE_MAJOR_VERSION } == true

/**
 * 사다리 생성 입력의 소유자·예약·근거 기록. 식별자 생성과 기록 조회는 호출 측에서 맡는다.
 * source별 근거 조합은 data-model §1 검증을 따른다. 기존 세 source의 조합은 stage-1.x와 같고,
 * stage-1.x 사다리가 새 source를 쓰지 못하게 막는 것은 [StageLadder.validate]가 맡는다.
 */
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

                // 직전 여정을 끝낸 프로필 변경과 마지막 단계를 깬 run. 긴 휴식 뒤 다시 쟀으면 측정도 함께 둔다.
                LadderSource.NEXT_JOURNEY -> {
                    required(profileChangeId, "profileChangeId")
                    required(basisRunId, "basisRunId")
                    absent(ladderReservationId, "ladderReservationId")
                    absent(goalChangeReservationId, "goalChangeReservationId")
                }

                // 예약 없이 마지막으로 적용한 측정만으로 첫 여정을 만든다(research §15).
                LadderSource.LEGACY_RESET -> {
                    required(basisMeasurementId, "basisMeasurementId")
                    absent(ladderReservationId, "ladderReservationId")
                    absent(goalChangeReservationId, "goalChangeReservationId")
                    absent(profileChangeId, "profileChangeId")
                }
            }
        }
}

/**
 * 004 data-model §1의 불변 사다리 머리 정보. 단계별 목표 목록은 저장하지 않는다.
 * 기존 도메인과 같이 Axis를 쓰되 WEIGHT는 허용하지 않는다.
 * 서버 메타데이터(revision·updatedAt)는 저장 계층에서 받은 값을 보존한다.
 * `stage-2.0.0`부터 사다리 하나가 여정 하나다. `stage-1.x` 사다리는 여정 필드가 모두 null인 채로 읽는다.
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
    // 아래는 stage-2.0.0 여정 필드다. 001 Journey와 1:1이며 stage-1.x 사다리는 비워 둔다.
    val journeyId: Id? = null,
    val journeyIndex: Int? = null,
    val kind: JourneyKind? = null,
    // DURATION 여정의 고정 시간. DISTANCE 여정의 고정 거리는 targetDistanceMeters에 둔다.
    val fixedDurationMs: Long? = null,
    val finalTargetDistanceMeters: Double? = null,
    val finalTargetRecordMs: Long? = null,
    // 마지막 단계 목표. HOLD는 고정값, EXTEND·REDUCE는 최종 목표나 중간 목표다.
    val journeyGoal: Goal? = null,
    val intermediateGoal: Boolean? = null,
    val previousLadderId: Id? = null,
    // 1단계 목표의 VDOT. EXTEND·REDUCE만 갖는다.
    val startVdot: Double? = null,
    // 첫 칸 크기. HOLD는 비율, EXTEND·REDUCE는 VDOT 점수다. 단계가 하나면 0이다.
    val firstGap: Double? = null,
) {
    val isJourney: Boolean
        get() = isJourneyRuleVersion(ruleVersion)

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
            if (source == LadderSource.FIRST_ASSESSMENT || isJourney) {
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
            if (isJourney) {
                validateJourney()
            } else {
                validateLegacy()
            }
            nested("firstPaceRange", firstPaceRange.validate())
            check(ruleVersion.isNotBlank(), "ruleVersion", ValidationCodes.REQUIRED)
            notBefore(createdAt, appliedAt, "appliedAt")
            atLeast(revision, 0, "revision")
        }

    /** stage-1.x 규칙. 여정 필드는 보지 않고 RECORD 사다리의 목표 거리만 맞춘다. */
    private fun Checks.validateLegacy() {
        check(source != LadderSource.NEXT_JOURNEY && source != LadderSource.LEGACY_RESET, "source", ValidationCodes.NOT_ALLOWED)
        if (axis == Axis.RECORD) {
            required(targetDistanceMeters, "targetDistanceMeters")
            number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
            check(firstStageGoal.distanceMeters == targetDistanceMeters, "targetDistanceMeters", ValidationCodes.MISMATCH)
        } else {
            absent(targetDistanceMeters, "targetDistanceMeters")
        }
    }

    /**
     * stage-2.0.0 여정 규칙(data-model §1 검증, FR-034·FR-035).
     * 직전 여정 번호 + 1 확인과 세계 기록 한계는 다른 사다리·계산기가 필요해 여기서 보지 않는다.
     */
    private fun Checks.validateJourney() {
        val config = StageRuleConfig.DEFAULT
        // 버티기 여정의 중간 목표(FR-010)는 고정값보다 작은 이정표다. 그 밖에는 여정 목표가 고정값을 그대로 쓴다.
        val isHoldIntermediate = kind == JourneyKind.HOLD && intermediateGoal == true
        check(axis == Axis.DURATION || axis == Axis.DISTANCE, "axis", ValidationCodes.NOT_ALLOWED)
        required(journeyId, "journeyId")
        required(journeyIndex, "journeyIndex")
        atLeast(journeyIndex, 1, "journeyIndex")
        // 첫 여정만 직전 여정이 없다.
        check((journeyIndex == 1) == (previousLadderId == null), "previousLadderId", ValidationCodes.MISMATCH)
        required(kind, "kind")
        kind?.let { check(it.accepts(axis), "kind", ValidationCodes.MISMATCH) }
        required(intermediateGoal, "intermediateGoal")
        required(journeyGoal, "journeyGoal")
        journeyGoal?.let {
            nested("journeyGoal", it.validateStageGoal())
            check(it.axis == axis, "journeyGoal.axis", ValidationCodes.MISMATCH)
        }
        when (axis) {
            Axis.DURATION -> {
                required(fixedDurationMs, "fixedDurationMs")
                check(
                    fixedDurationMs == null || fixedDurationMs in config.minDurationMs..config.maxDurationMs,
                    "fixedDurationMs",
                    ValidationCodes.OUT_OF_RANGE,
                )
                absent(targetDistanceMeters, "targetDistanceMeters")
                absent(finalTargetRecordMs, "finalTargetRecordMs")
                number(finalTargetDistanceMeters, "finalTargetDistanceMeters", range = config.minDistanceMeters..config.maxDistanceMeters)
                if (isHoldIntermediate) {
                    val goal = journeyGoal?.durationMs
                    check(
                        goal != null && fixedDurationMs != null && goal < fixedDurationMs,
                        "journeyGoal.durationMs",
                        ValidationCodes.OUT_OF_RANGE,
                    )
                } else {
                    check(journeyGoal?.durationMs == fixedDurationMs, "journeyGoal.durationMs", ValidationCodes.MISMATCH)
                }
                if (kind == JourneyKind.EXTEND) {
                    check(firstStageGoal.durationMs == fixedDurationMs, "firstStageGoal.durationMs", ValidationCodes.MISMATCH)
                    required(firstStageGoal.distanceMeters, "firstStageGoal.distanceMeters")
                    required(journeyGoal?.distanceMeters, "journeyGoal.distanceMeters")
                }
            }

            Axis.DISTANCE -> {
                required(targetDistanceMeters, "targetDistanceMeters")
                number(targetDistanceMeters, "targetDistanceMeters", range = config.minDistanceMeters..config.maxDistanceMeters)
                absent(fixedDurationMs, "fixedDurationMs")
                absent(finalTargetDistanceMeters, "finalTargetDistanceMeters")
                atLeast(finalTargetRecordMs, config.minRecordMs, "finalTargetRecordMs")
                if (isHoldIntermediate) {
                    val goal = journeyGoal?.distanceMeters
                    check(
                        goal != null && targetDistanceMeters != null && goal < targetDistanceMeters,
                        "journeyGoal.distanceMeters",
                        ValidationCodes.OUT_OF_RANGE,
                    )
                } else {
                    check(journeyGoal?.distanceMeters == targetDistanceMeters, "journeyGoal.distanceMeters", ValidationCodes.MISMATCH)
                }
                if (kind == JourneyKind.REDUCE) {
                    check(firstStageGoal.distanceMeters == targetDistanceMeters, "firstStageGoal.distanceMeters", ValidationCodes.MISMATCH)
                    required(firstStageGoal.targetTimeMs, "firstStageGoal.targetTimeMs")
                    required(journeyGoal?.targetTimeMs, "journeyGoal.targetTimeMs")
                }
            }

            else -> {
                Unit
            }
        }
        when (kind) {
            JourneyKind.HOLD -> {
                absent(startVdot, "startVdot")
            }

            JourneyKind.EXTEND, JourneyKind.REDUCE -> {
                required(startVdot, "startVdot")
                number(startVdot, "startVdot", exclusiveMin = 0.0)
            }

            null -> {
                Unit
            }
        }
        required(firstGap, "firstGap")
        if (maxStageNumber == 1) {
            check(firstGap == null || firstGap == 0.0, "firstGap", ValidationCodes.OUT_OF_RANGE)
        } else if (kind != null) {
            val maxGap = if (kind == JourneyKind.HOLD) MAX_HOLD_FIRST_GAP_RATIO else MAX_VDOT_FIRST_GAP
            number(firstGap, "firstGap", exclusiveMin = 0.0, range = 0.0..maxGap)
        }
    }

    companion object {
        // data-model §1 firstGap 상한. HOLD는 비율, EXTEND·REDUCE는 VDOT 점수다.
        const val MAX_HOLD_FIRST_GAP_RATIO = 0.10
        const val MAX_VDOT_FIRST_GAP = 1.0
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
