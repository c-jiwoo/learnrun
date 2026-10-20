package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.LadderReservation

/**
 * 사다리 예약을 그대로 쓸지 판단(004 FR-033). 004가 구현하고 소유한다. 003 PendingProposalRefresher와 004 prepareStart가 같은 함수를 부른다.
 * 004 선언이 아직 없어 003이 계약(contracts/android-interfaces.md) 그대로 자리를 잡아 둔다. 004가 이 선언을 가져가 구현한다.
 */
fun interface LadderReplacementRule {
    /** 예약 당시 축·목표와 지금 적용 중인 [effectiveAxis]·[effectiveGoal]을 비교한다. 주간 빈도만 바뀐 경우는 [ReservationCheck.Keep]이다. */
    fun checkReservation(
        reservation: LadderReservation,
        effectiveAxis: Axis,
        effectiveGoal: Goal?,
        targetDistanceMeters: Double?,
    ): ReservationCheck
}

sealed interface ReservationCheck {
    data object Keep : ReservationCheck

    data object Cancel : ReservationCheck
}
