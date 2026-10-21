package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageSelection

/** 선택 의도를 현재 사다리로 해석한다. 상태와 시작 전 선택은 변경하지 않는다. */
class SelectionPolicy(
    private val calculator: LadderCalculator = LadderCalculator(),
) {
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
            // 낮은 단계 유지·인터벌의 정책은 T049·T062에서 추가한다. 현재 단계로 대신 출발시키지 않는다.
            if (selection.kind == RunSlotKind.INTERVAL ||
                (selection.kind == RunSlotKind.MAINTENANCE && selection.stage != StageSelection.Current)
            ) {
                return DomainResult.Failure(DomainError.Unavailable())
            }
            val isChallenge = selection.kind == RunSlotKind.CHALLENGE
            val target =
                if (isChallenge) {
                    if (current.isMaxStage) return validationFailure("CHALLENGE_UNAVAILABLE")
                    calculator.stepAt(ladder, current.stageNumber + 1) ?: return validationFailure("CHALLENGE_UNAVAILABLE")
                } else {
                    current
                }
            return DomainResult.Success(
                ResolvedRunTarget(
                    kind = selection.kind,
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = current.stageNumber,
                    selectedStageNumber = current.stageNumber,
                    challengeStageNumber = if (isChallenge) target.stageNumber else null,
                    challengeGoal = if (isChallenge) target.maintenanceGoal else null,
                    goal = target.maintenanceGoal,
                    paceRange = target.paceRange,
                    intervalStyle = null,
                ),
            )
        } catch (_: IllegalArgumentException) {
            // 저장된 사다리의 검증 실패·지원하지 않는 규칙 버전도 호출 측이 갱신할 수 있는 오류로 돌려준다.
            return validationFailure("SELECTION_STALE")
        }
    }
}
