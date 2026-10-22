package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState

/** 순수 교체 계획. failure가 있으면 저장할 변경이 없으며 호출 측은 필요한 근거를 복원한 뒤 재시도한다. */
data class ReplacementDecision(
    val effectiveProfile: UserProfile,
    val goalChanges: List<GoalChangeReservation>,
    val reservations: List<LadderReservation>,
    val ladder: StageLadder? = null,
    val replacement: LadderReplacementHistory? = null,
    val stageState: StageState? = null,
    val pendingReplacement: PendingReplacement? = null,
    val reselectionRequired: Boolean = false,
    val failure: ReplacementFailure? = null,
)

enum class ReplacementFailure {
    INVALID_INPUT,
    MISSING_LADDER,
    MISSING_APPLIED_PROFILE_GOAL,
    MISSING_BASIS_RUN,
    MISSING_APPLIED_MEASUREMENT,
    MISSING_BASIS_PACE,
}
