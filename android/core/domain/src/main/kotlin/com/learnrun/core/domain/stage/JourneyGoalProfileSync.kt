package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.GoalProfileMapper
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 2026-11-09 이전 규칙으로 만든 늘리기·줄이기 여정의 프로필 맞춤(002 T187, 목표 하나로 합치기, 002 FR-029).
 *
 * 그때는 프로필 최종 목표를 비워 둬도 사다리가 여정 목표(journeyGoal)를 따로 정했다. 그래서 홈은 여정 목표를 보이는데
 * 설정은 최종 목표가 비어 보인다. 진행 중인 늘리기·줄이기 여정(중간 목표가 아닌 것)이 있고 프로필 최종 목표가 비어 있으면
 * 프로필 최종 목표를 여정 목표로 채우는 patch를 만든다. 프로필 목표가 아예 없으면 고정값도 사다리 값으로 채운다.
 * 예전 기록 줄이기(RECORD) 프로필은 거리 고정으로 저장한다(002 FR-005).
 *
 * 이 맞춤은 목표 변경(004 FR-042)이 아니다. [JourneyTransitionRule]은 프로필 최종 목표가 늘리기·줄이기 사다리의
 * journeyGoal과 같으면 같은 여정으로 보므로 여정을 새로 만들지 않는다. 축·고정값이 사다리와 다르거나 최종 목표가 이미
 * 있으면 사용자가 정한 목표라 건드리지 않고 null을 돌려준다. 한 번 채우면 다시 null이라 여러 번 불러도 된다.
 */
object JourneyGoalProfileSync {
    fun patchFor(
        profile: UserProfile,
        ladder: StageLadder?,
        config: StageRuleConfig = StageRuleConfig.DEFAULT,
    ): ProfilePatch? {
        if (ladder == null || ladder.userId != profile.userId || !ladder.isJourney || ladder.intermediateGoal != false) return null
        val journeyGoal = ladder.journeyGoal ?: return null
        val goal = profile.goal
        return when (ladder.kind) {
            JourneyKind.EXTEND -> {
                if (ladder.axis != Axis.DURATION || profile.axis != Axis.DURATION || goal?.distanceMeters != null) return null
                val fixed = ladder.fixedDurationMs ?: return null
                if ((goal?.durationMs ?: config.defaultFixedDurationMs) != fixed) return null
                val final = journeyGoal.distanceMeters ?: return null
                GoalProfileMapper.toPatch(Axis.DURATION, GoalInput(durationMs = fixed, distanceMeters = final))
            }

            JourneyKind.REDUCE -> {
                if (ladder.axis != Axis.DISTANCE || goal?.targetTimeMs != null) return null
                val profileFixed =
                    when (profile.axis) {
                        Axis.DISTANCE -> goal?.distanceMeters
                        Axis.RECORD -> profile.targetDistanceMeters ?: goal?.distanceMeters
                        else -> return null
                    }
                val fixed = ladder.targetDistanceMeters ?: return null
                if ((profileFixed ?: config.defaultFixedDistanceMeters) != fixed) return null
                val final = journeyGoal.targetTimeMs ?: return null
                GoalProfileMapper.toPatch(Axis.DISTANCE, GoalInput(distanceMeters = fixed, targetTimeMs = final))
            }

            else -> {
                null
            }
        }
    }
}
