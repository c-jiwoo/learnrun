package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan

/** 선택 의도를 현재 사다리로 해석한다. 상태와 시작 전 선택은 변경하지 않는다. */
class SelectionPolicy(
    private val calculator: LadderCalculator = LadderCalculator(),
) {
    private val rules = DefaultLadderRules()

    /** Room에서 함께 읽은 현재 유지 목표와 도전 목표를 해석하며 사다리를 역산하지 않는다. */
    fun resolve(
        plan: TodayRunPlan,
        selection: RunSelection,
    ): DomainResult<ResolvedRunTarget> {
        if (plan.readiness != StageReadiness.READY) return validationFailure("STAGE_NOT_READY")
        val maintenance = plan.maintenance ?: return validationFailure("SELECTION_STALE")
        val challenge = plan.challenge ?: return validationFailure("SELECTION_STALE")
        if (
            plan.axis != maintenance.axis || plan.ladderId != maintenance.ladderId ||
            plan.currentStageNumber != maintenance.currentStageNumber || maintenance.currentStageNumber < 1 ||
            maintenance.selectedStageNumber != maintenance.currentStageNumber || maintenance.kind != RunSlotKind.MAINTENANCE ||
            maintenance.challengeStageNumber != null || maintenance.challengeGoal != null || maintenance.intervalStyle != null ||
            !validGoal(maintenance.goal, maintenance) || maintenance.paceRange.validate() is DomainResult.Failure
        ) {
            return validationFailure("SELECTION_STALE")
        }
        if (challenge is ChallengeAvailability.Available &&
            (
                challenge.targetStage.toLong() != maintenance.currentStageNumber.toLong() + 1 ||
                    !validGoal(challenge.goal, maintenance) || challenge.paceRange.validate() is DomainResult.Failure
            )
        ) {
            return validationFailure("SELECTION_STALE")
        }

        if (selection.kind != RunSlotKind.CHALLENGE) {
            val style =
                if (selection.kind == RunSlotKind.INTERVAL) {
                    plan.intervalStyle ?: return validationFailure("SELECTION_STALE")
                } else {
                    null
                }
            val resolved =
                when (val stage = selection.stage) {
                    StageSelection.Current -> DomainResult.Success(maintenance)
                    is StageSelection.Lower -> resolveLower(plan, maintenance, stage.stageNumber)
                }
            return resolved.map { target ->
                target.copy(kind = selection.kind, intervalStyle = style)
            }
        }
        val available =
            when (challenge) {
                ChallengeAvailability.MaxStageReached -> return validationFailure("CHALLENGE_UNAVAILABLE")
                is ChallengeAvailability.Available -> challenge
            }
        val targetStage = selection.challengeTargetStage ?: available.targetStage
        if (targetStage == available.targetStage) {
            return DomainResult.Success(
                maintenance.copy(
                    kind = RunSlotKind.CHALLENGE,
                    challengeStageNumber = available.targetStage,
                    challengeGoal = available.goal,
                    goal = available.goal,
                    paceRange = available.paceRange,
                ),
            )
        }
        return resolveHigher(plan, maintenance, targetStage)
    }

    /** 홈에서 고른 현재 + 2 이상 도전 대상. 계획에 담긴 그 단계 목표만 쓰고 사다리를 역산하지 않는다. */
    private fun resolveHigher(
        plan: TodayRunPlan,
        maintenance: ResolvedRunTarget,
        number: Int,
    ): DomainResult<ResolvedRunTarget> {
        val current = maintenance.currentStageNumber
        // 이미 열린 단계를 도전 대상으로 넘기면 홈 화면이 오래된 계획을 본 것이다.
        if (number <= current) return validationFailure("SELECTION_STALE")
        val target = plan.challengeTargets[number] ?: return validationFailure("CHALLENGE_UNAVAILABLE")
        if (
            plan.challengeTargets.size >= StageRuleConfig.DEFAULT.maxStagesPerLadder ||
            target.kind != RunSlotKind.CHALLENGE || target.challengeStageNumber != number ||
            target.currentStageNumber != current || target.selectedStageNumber != current ||
            target.ladderId != maintenance.ladderId || target.axis != maintenance.axis ||
            target.targetDistanceMeters != maintenance.targetDistanceMeters ||
            target.challengeGoal != target.goal || target.intervalStyle != null ||
            !validGoal(target.goal, maintenance) || target.paceRange.validate() is DomainResult.Failure ||
            rules.clamp(target.axis, target.goal, target.targetDistanceMeters) != target.goal
        ) {
            return validationFailure("SELECTION_STALE")
        }
        return DomainResult.Success(target)
    }

    private fun resolveLower(
        plan: TodayRunPlan,
        maintenance: ResolvedRunTarget,
        number: Int,
    ): DomainResult<ResolvedRunTarget> {
        val stages = plan.selectableStages ?: return validationFailure("SELECTION_STALE")
        val current = maintenance.currentStageNumber
        if (
            stages.first < 1 || stages.last != current ||
            current.toLong() - stages.first !in 0L until StageRuleConfig.DEFAULT.maxStagesPerLadder.toLong() ||
            number !in stages || number >= current ||
            plan.lowerStageTargets.size >= StageRuleConfig.DEFAULT.maxStagesPerLadder
        ) {
            return validationFailure("SELECTION_STALE")
        }
        // 목표를 역산하거나 누락된 단계를 현재 목표로 대체하지 않는다.
        if (plan.lowerStageTargets.any { (index, target) ->
                index !in stages || index >= current || target.selectedStageNumber != index ||
                    target.currentStageNumber != current || target.ladderId != maintenance.ladderId ||
                    target.axis != maintenance.axis || target.targetDistanceMeters != maintenance.targetDistanceMeters ||
                    target.kind != RunSlotKind.MAINTENANCE || target.challengeStageNumber != null ||
                    target.challengeGoal != null || target.intervalStyle != null ||
                    !validGoal(target.goal, maintenance) || target.paceRange.validate() is DomainResult.Failure ||
                    rules.clamp(target.axis, target.goal, target.targetDistanceMeters) != target.goal
            }
        ) {
            return validationFailure("SELECTION_STALE")
        }
        val target = plan.lowerStageTargets[number] ?: return validationFailure("SELECTION_STALE")
        return DomainResult.Success(target)
    }

    private fun validGoal(
        goal: Goal,
        maintenance: ResolvedRunTarget,
    ): Boolean =
        goal.axis == maintenance.axis && goal.validate() is DomainResult.Success &&
            when (goal.axis) {
                Axis.DURATION, Axis.DISTANCE -> maintenance.targetDistanceMeters == null
                Axis.RECORD -> goal.targetTimeMs != null && goal.distanceMeters == maintenance.targetDistanceMeters
                Axis.WEIGHT -> false
            }

    fun resolve(
        state: StageState?,
        ladder: StageLadder?,
        selection: RunSelection,
        profile: UserProfile,
    ): DomainResult<ResolvedRunTarget> {
        if (state == null || ladder == null) return validationFailure("STAGE_NOT_READY")
        if (
            state.validate() is DomainResult.Failure ||
            state.userId != profile.userId || state.userId != ladder.userId ||
            state.ladderId != ladder.id || state.axis != ladder.axis ||
            state.firstStageNumber != ladder.firstStageNumber || state.firstStageGoal != ladder.firstStageGoal
        ) {
            return validationFailure("SELECTION_STALE")
        }

        try {
            val current = calculator.stepAt(ladder, state.currentStageNumber) ?: return validationFailure("SELECTION_STALE")
            val isChallenge = selection.kind == RunSlotKind.CHALLENGE
            val target =
                if (isChallenge) {
                    if (current.isMaxStage) return validationFailure("CHALLENGE_UNAVAILABLE")
                    // 대상을 고르지 않았으면 주간 기본 배치와 같은 현재 + 1이다. 목표·페이스는 대상 단계 그대로다(FR-006).
                    val number = selection.challengeTargetStage ?: (current.stageNumber + 1)
                    if (number <= current.stageNumber) return validationFailure("SELECTION_STALE")
                    calculator.stepAt(ladder, number) ?: return validationFailure("CHALLENGE_UNAVAILABLE")
                } else {
                    when (val stage = selection.stage) {
                        StageSelection.Current -> {
                            current
                        }

                        is StageSelection.Lower -> {
                            if (stage.stageNumber < ladder.firstStageNumber || stage.stageNumber >= current.stageNumber) {
                                return validationFailure("SELECTION_STALE")
                            }
                            calculator.stepAt(ladder, stage.stageNumber) ?: return validationFailure("SELECTION_STALE")
                        }
                    }
                }
            return DomainResult.Success(
                ResolvedRunTarget(
                    kind = selection.kind,
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = current.stageNumber,
                    selectedStageNumber = if (isChallenge) current.stageNumber else target.stageNumber,
                    challengeStageNumber = if (isChallenge) target.stageNumber else null,
                    challengeGoal = if (isChallenge) target.maintenanceGoal else null,
                    goal = target.maintenanceGoal,
                    paceRange = target.paceRange,
                    intervalStyle =
                        if (selection.kind == RunSlotKind.INTERVAL) {
                            if (profile.experience == Experience.NEW) IntervalStyle.WALK_RUN else IntervalStyle.STANDARD
                        } else {
                            null
                        },
                ),
            )
        } catch (_: IllegalArgumentException) {
            // 저장된 사다리의 검증 실패·지원하지 않는 규칙 버전도 호출 측이 갱신할 수 있는 오류로 돌려준다.
            return validationFailure("SELECTION_STALE")
        }
    }
}
