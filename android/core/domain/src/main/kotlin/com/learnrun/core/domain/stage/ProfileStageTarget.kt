package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile

/**
 * 프로필 축·목표를 스테이지가 쓰는 축·목표로 읽는다. 프로필에서 스테이지로 넘어가는 경계에서만 쓴다.
 *
 * 체중 줄이기(WEIGHT)는 프로필에 그대로 저장하고, 스테이지에서는 목표 없는 이어 달리는 시간(DURATION) 사다리로 해석한다.
 * 나머지 축은 값을 그대로 넘긴다. 결과의 [axis]는 WEIGHT가 아니므로 스테이지 쪽 "WEIGHT 축 금지" 검사는 그대로 둔다.
 */
data class ProfileStageTarget(
    val axis: Axis,
    val goal: Goal?,
    val targetDistanceMeters: Double?,
) {
    init {
        require(axis != Axis.WEIGHT) { "WEIGHT is not a running stage axis" }
    }

    companion object {
        fun of(
            axis: Axis,
            goal: Goal?,
            targetDistanceMeters: Double?,
        ): ProfileStageTarget =
            if (axis == Axis.WEIGHT) {
                ProfileStageTarget(Axis.DURATION, goal = null, targetDistanceMeters = null)
            } else {
                ProfileStageTarget(axis, goal, targetDistanceMeters)
            }

        /** 프로필에 축이 없으면 null이다. */
        fun of(profile: UserProfile): ProfileStageTarget? = profile.axis?.let { of(it, profile.goal, profile.targetDistanceMeters) }
    }
}
