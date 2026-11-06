package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import java.time.Instant

/**
 * 순수 여정 전환 계획(research §8). failure가 있으면 저장할 변경이 없으며 호출 측은 필요한 근거를 복원한 뒤 재시도한다.
 * 새 여정을 만들면 [ladder]·[journey]·[endedJourney]·[replacement]·[stageState]가 함께 채워지고 한 트랜잭션에 저장한다.
 */
data class ReplacementDecision(
    val effectiveProfile: UserProfile,
    val goalChanges: List<GoalChangeReservation>,
    val reservations: List<LadderReservation>,
    val ladder: StageLadder? = null,
    val replacement: LadderReplacementHistory? = null,
    val stageState: StageState? = null,
    // stage-2.0.0부터 재측정 교체 예약을 적용하지 않아 늘 null·false다. 003·005가 읽기를 걷어낼 때까지 남긴다(T134).
    val pendingReplacement: PendingReplacement? = null,
    val reselectionRequired: Boolean = false,
    val failure: ReplacementFailure? = null,
    // 새 여정과 1:1인 001 Journey.
    val journey: Journey? = null,
    // 새 여정을 만들며 끝낼 직전 001 Journey.
    val endedJourney: JourneyEnding? = null,
)

/** 직전 여정 종료(FR-035). 저장소가 저장된 001 `Journey`의 `endedAt`·`endReason`을 이 값으로 채운다. */
data class JourneyEnding(
    val journeyId: Id,
    val endedAt: Instant,
    val reason: JourneyEndReason,
)

enum class ReplacementFailure {
    INVALID_INPUT,
    MISSING_LADDER,
    MISSING_APPLIED_PROFILE_GOAL,
    MISSING_BASIS_RUN,
    MISSING_APPLIED_MEASUREMENT,
    MISSING_BASIS_PACE,

    // 근거 기록은 있지만 쉬지 않고 달린 거리·시간이 없거나 0이라 1단계를 계산할 수 없다(research §9 근거 부족).
    INSUFFICIENT_BASIS,
}
