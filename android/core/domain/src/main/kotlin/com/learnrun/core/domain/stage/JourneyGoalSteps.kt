package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.stage.JourneyKind
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * 늘리기·줄이기 여정 목표 +/− 조절기가 고를 수 있는 값(004 FR-010, 2026-11-10).
 *
 * [values]는 쉬운 값에서 어려운 값 순서이고 [startIndex]가 처음 보여 줄 값이다. [ownGoal]이면 시작 값이 넣은 최종 목표다.
 * 조절기는 004 계산·검사를 바꾸지 않는다. 모든 값은 후보([JourneyPreview.intermediateOptions])이거나
 * 직접 입력 범위([JourneyGoalRange]) 안이고 그 단위에 맞아 `JourneyRules.selectJourneyGoal`이 그대로 받는다.
 */
class JourneyGoalSteps private constructor(
    val kind: JourneyKind,
    val values: List<Goal>,
    val startIndex: Int,
    val ownGoal: Boolean,
) {
    val start: Goal
        get() = values[startIndex]

    /** [goal]의 위치. 조절기 값이 아니면 -1이다. */
    fun indexOf(goal: Goal?): Int {
        if (goal == null) return -1
        val target = difficulty(kind, goal) ?: return -1
        return values.indexOfFirst { abs(difficulty(kind, it)!! - target) < EPSILON }
    }

    val easiest: Goal
        get() = values.first()

    val hardest: Goal
        get() = values.last()

    companion object {
        /**
         * - 시작 값: 넣은 최종 목표([finalTarget])가 기본 선택([default])과 같으면(30단계로 닿음) 그 값, 아니면 어려운 쪽 끝이다.
         * - 어려운 쪽 끝: [range]의 가장 어려운 값(없으면 [default]). 거리는 0.5km 단위로 내린다.
         * - 쉬운 쪽 끝: 넣은 목표가 닿으면 그 값, 아니면 [range]의 가장 쉬운 값이고 거리는 0.5km 단위로 올린다.
         * - 단위로 맞춘 끝 값이 반대쪽 끝을 넘으면 맞추지 않은 값을 쓴다.
         * - 사이 값은 거리 0.5km, 기록 1분 간격이다.
         * 버티기이거나 [default]가 없으면 null이다(버티기는 이정표 후보를 그대로 쓴다).
         */
        fun of(
            kind: JourneyKind,
            default: Goal?,
            range: JourneyGoalRange?,
            finalTarget: Goal?,
        ): JourneyGoalSteps? {
            if (kind == JourneyKind.HOLD || default == null) return null
            val step = stepOf(kind)
            val own = finalTarget?.takeIf { same(kind, it, default) }
            val defaultValue = difficulty(kind, default) ?: return null
            val rangeHard = range?.hardest?.let { difficulty(kind, it) } ?: defaultValue
            val rangeEasy = range?.easiest?.let { difficulty(kind, it) } ?: defaultValue
            val rawHard = maxOf(rangeHard, defaultValue)
            val easyLimit = if (own != null) defaultValue else minOf(rangeEasy, rawHard)
            val hard = snapDown(kind, rawHard, step).takeIf { it >= easyLimit - EPSILON } ?: rawHard
            val easy =
                if (own != null) {
                    defaultValue
                } else {
                    snapUp(kind, easyLimit, step).takeIf { it <= hard + EPSILON } ?: easyLimit
                }
            val grid = mutableListOf<Double>()
            var next = floor(easy / step + 1 - EPSILON) * step
            if (next < easy + EPSILON) next += step
            while (next < hard - EPSILON) {
                grid += next
                next += step
            }
            val all =
                (
                    listOf(
                        easy,
                    ) + grid + hard
                ).fold(mutableListOf<Double>()) { acc, v -> acc.apply { if (none { abs(it - v) < EPSILON }) add(v) } }
            val values = all.map { goalOf(kind, default, it) }
            return JourneyGoalSteps(
                kind = kind,
                values = values,
                startIndex = if (own != null) 0 else values.lastIndex,
                ownGoal = own != null,
            )
        }

        // 클수록 어렵다. 늘리기는 거리(m), 줄이기는 목표 기록을 뺀 값(ms)이다.
        private fun difficulty(
            kind: JourneyKind,
            goal: Goal,
        ): Double? =
            when (kind) {
                JourneyKind.EXTEND -> goal.distanceMeters
                JourneyKind.REDUCE -> goal.targetTimeMs?.let { -it.toDouble() }
                JourneyKind.HOLD -> null
            }

        private fun same(
            kind: JourneyKind,
            a: Goal,
            b: Goal,
        ): Boolean {
            val x = difficulty(kind, a) ?: return false
            val y = difficulty(kind, b) ?: return false
            return abs(x - y) < EPSILON
        }

        private fun stepOf(kind: JourneyKind): Double = if (kind == JourneyKind.EXTEND) DISTANCE_STEP_METERS else RECORD_STEP_MS

        // 거리만 0.5km 단위로 맞춘다. 기록 끝 값은 004가 이미 분 단위로 맞췄다.
        private fun snapDown(
            kind: JourneyKind,
            value: Double,
            step: Double,
        ): Double = if (kind == JourneyKind.EXTEND) floor(value / step + EPSILON) * step else value

        private fun snapUp(
            kind: JourneyKind,
            value: Double,
            step: Double,
        ): Double = if (kind == JourneyKind.EXTEND) ceil(value / step - EPSILON) * step else value

        private fun goalOf(
            kind: JourneyKind,
            template: Goal,
            value: Double,
        ): Goal =
            if (kind == JourneyKind.EXTEND) {
                template.copy(distanceMeters = Math.round(value * 10) / 10.0)
            } else {
                template.copy(targetTimeMs = Math.round(-value))
            }

        private const val DISTANCE_STEP_METERS = 500.0
        private const val RECORD_STEP_MS = 60_000.0
        private const val EPSILON = 1e-6
    }
}
