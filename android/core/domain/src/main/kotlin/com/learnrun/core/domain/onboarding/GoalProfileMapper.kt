package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch

/**
 * 목표 입력을 001 프로필 patch로 바꾼다(research R4). 축·목표 거리·목표를 항상 함께 써서 이전 축 전용 값을 지운다.
 * 현재 체중은 011 addManual이 쓰므로 patch하지 않는다.
 */
object GoalProfileMapper {
    fun toPatch(
        axis: Axis,
        input: GoalInput,
    ): ProfilePatch =
        ProfilePatch(
            axis = Patch.Set(axis),
            targetDistanceMeters = Patch.Set(if (axis == Axis.RECORD) input.distanceMeters else null),
            goal = Patch.Set(goalOf(axis, input)),
        )

    private fun goalOf(
        axis: Axis,
        input: GoalInput,
    ): Goal? =
        when (axis) {
            // 고정 시간 + 선택 최종 목표 거리(FR-029). 고정값이 없으면 최종 목표도 남기지 않는다(FR-005).
            Axis.DURATION -> {
                input.durationMs?.let { Goal(axis, durationMs = it, distanceMeters = input.distanceMeters) }
            }

            // 고정 거리 + 선택 최종 목표 기록(FR-008). 고정값이 없으면 최종 목표도 남기지 않는다(FR-005).
            Axis.DISTANCE -> {
                input.distanceMeters?.let { Goal(axis, distanceMeters = it, targetTimeMs = input.targetTimeMs) }
            }

            // 목표 기록을 비워도 목표 거리만 담은 goal을 둔다(001 계약 1.1.0).
            Axis.RECORD -> {
                input.distanceMeters?.let { Goal(axis, distanceMeters = it, targetTimeMs = input.targetTimeMs) }
            }

            Axis.WEIGHT -> {
                if (input.targetWeightKg != null || input.periodWeeks != null) {
                    Goal(axis, targetWeightKg = input.targetWeightKg, periodWeeks = input.periodWeeks)
                } else {
                    null
                }
            }
        }
}
