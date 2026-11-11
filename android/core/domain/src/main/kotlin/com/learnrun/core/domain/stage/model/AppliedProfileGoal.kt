package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleConfig

/** null인 래퍼는 이전 저장값의 미확인 상태, goal=null은 목표를 설정하지 않은 프로필이다. */
data class AppliedProfileGoal(
    val axis: Axis,
    val goal: Goal?,
    val targetDistanceMeters: Double?,
) {
    fun validate(): DomainResult<AppliedProfileGoal> =
        validated {
            check(axis != Axis.WEIGHT, "axis", ValidationCodes.NOT_ALLOWED)
            goal?.let {
                nested("goal", it.validate())
                check(it.axis == axis, "goal.axis", ValidationCodes.MISMATCH)
            }
            if (axis == Axis.RECORD) {
                required(targetDistanceMeters, "targetDistanceMeters")
                number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
                goal?.let { check(it.distanceMeters == targetDistanceMeters, "targetDistanceMeters", ValidationCodes.MISMATCH) }
            } else {
                absent(targetDistanceMeters, "targetDistanceMeters")
            }
        }

    companion object {
        /** 단계 목표나 수정 시각 대신 프로필 축에 해당하는 값만 보관한다. */
        fun from(
            axis: Axis,
            goal: Goal?,
            targetDistanceMeters: Double? = null,
        ): AppliedProfileGoal {
            require(goal == null || goal.axis == axis) { "Profile goal must match the axis" }
            val canonicalGoal =
                goal?.let {
                    when (axis) {
                        Axis.DURATION -> Goal(axis, durationMs = it.durationMs)
                        Axis.DISTANCE -> Goal(axis, distanceMeters = it.distanceMeters)
                        Axis.RECORD -> Goal(axis, distanceMeters = it.distanceMeters, targetTimeMs = it.targetTimeMs)
                        Axis.WEIGHT -> throw IllegalArgumentException("WEIGHT is not a running stage axis")
                    }
                }
            return AppliedProfileGoal(
                axis,
                canonicalGoal,
                if (axis == Axis.RECORD) targetDistanceMeters ?: canonicalGoal?.distanceMeters else null,
            ).also { require(it.validate() is DomainResult.Success) { "Invalid applied profile goal" } }
        }

        /**
         * stage-2.0.0 여정이 적용한 프로필 값(research §2·§8). 여정 축·고정값·최종 목표만 남긴다.
         * 서버 `StageRuleValidator.profileTarget`과 같은 매핑이다. 시간 고정은 `Goal(DURATION, 고정 시간, 최종 목표 거리)`,
         * 거리 고정(이전 RECORD 포함)은 `Goal(DISTANCE, 고정 거리, 최종 목표 기록)`이고 targetDistanceMeters는 비운다.
         * 고정값이 비었으면 30분·5km로 본다. 체중 줄이기는 [ProfileStageTarget]이 이미 최종 목표 없는 30분으로 바꿔 둔다.
         */
        fun forJourney(
            target: ProfileStageTarget,
            config: StageRuleConfig = StageRuleConfig.DEFAULT,
        ): AppliedProfileGoal {
            val goal = target.goal
            val canonical =
                when (target.axis) {
                    Axis.DURATION -> {
                        Goal(
                            Axis.DURATION,
                            durationMs = goal?.durationMs ?: config.defaultFixedDurationMs,
                            distanceMeters = goal?.distanceMeters,
                        )
                    }

                    Axis.DISTANCE, Axis.RECORD -> {
                        val fixed =
                            (if (target.axis == Axis.RECORD) target.targetDistanceMeters ?: goal?.distanceMeters else goal?.distanceMeters)
                                ?: config.defaultFixedDistanceMeters
                        Goal(Axis.DISTANCE, distanceMeters = fixed, targetTimeMs = goal?.targetTimeMs)
                    }

                    Axis.WEIGHT -> {
                        throw IllegalArgumentException("WEIGHT is not a running stage axis")
                    }
                }
            return AppliedProfileGoal(canonical.axis, canonical, null).also {
                require(it.validate() is DomainResult.Success) { "Invalid journey profile goal" }
            }
        }

        /**
         * 여정 목표를 고른 뒤([JourneyRules.selectJourneyGoal]) 여정이 적용한 프로필 값.
         * 늘리기·줄이기는 고른 여정 목표가 곧 프로필 최종 목표라(목표 하나로 합치기, 002 FR-029) 고정값 + [JourneyPreview.finalTarget]으로
         * 남긴다. 서버 `profileMatches`가 이 값의 최종 목표를 사다리 최종 목표와 견주므로 예전 프로필 값을 남기면 사다리를 거절한다.
         * 버티기는 프로필을 바꾸지 않으므로 [profile]을 그대로 쓴다.
         */
        fun forJourney(
            preview: JourneyPreview,
            profile: AppliedProfileGoal,
        ): AppliedProfileGoal {
            if (preview.kind == JourneyKind.HOLD) return profile
            val goal =
                if (preview.axis == Axis.DURATION) {
                    Goal(Axis.DURATION, durationMs = preview.fixedDurationMs, distanceMeters = preview.finalTarget?.distanceMeters)
                } else {
                    Goal(Axis.DISTANCE, distanceMeters = preview.targetDistanceMeters, targetTimeMs = preview.finalTarget?.targetTimeMs)
                }
            return AppliedProfileGoal(goal.axis, goal, null).also {
                require(it.validate() is DomainResult.Success) { "Invalid journey profile goal" }
            }
        }
    }
}
