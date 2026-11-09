package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.LadderRecommendation
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.LadderRules
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * 유효 측정으로 사다리 1단계 목표·이유·목표 페이스 범위를 추천한다(FR-012~014, research R8). 같은 입력이면 같은 출력이다(SC-002).
 * 증가분·범위는 [LadderRules](004)에서 읽고 수치를 복제하지 않는다.
 *
 * 1. 기본값: 시간은 버틴 시간 × 0.8, 거리는 거리 × 0.8, 기록 줄이기는 예상 기록 × 1.05
 * 2. 체감 강도 4~5면 한 칸 쉽게, 3. "조금 쉽게"는 거기서 한 칸 더 쉽게
 * 4. 각 단계 뒤 범위로 맞추고, 5. 표시·저장 단위(분 내림, 10m 내림, 초 올림)로 맞춘 뒤 다시 범위를 적용한다.
 */
object LadderRecommender {
    fun recommend(
        measurement: MeasurementResult,
        axis: Axis,
        goal: Goal?,
        targetDistanceMeters: Double?,
        rules: LadderRules,
    ): LadderRecommendation {
        require(axis != Axis.WEIGHT) { "체중 목표는 달리기 스테이지 사다리 대상이 아니다" }
        require(measurement.valid) { "무효 측정으로는 추천하지 않는다" }
        val target = targetDistanceMeters ?: goal?.distanceMeters?.takeIf { axis == Axis.RECORD }
        val pace = requireNotNull(measurement.comfortablePaceSecPerKm) { "유효 측정에는 편한 페이스가 있다" }
        val base = rules.clamp(axis, baseGoal(measurement, axis, target, pace), target)
        val eased = measurement.perceivedExertion in AssessmentRules.EASE_EXERTION
        val first = fit(axis, if (eased) easeOnce(base, axis, target, rules) else base, target, rules)
        return LadderRecommendation(
            firstGoal = first,
            reason = reason(measurement, axis, first, target, pace, eased),
            pace = PaceRange(pace - AssessmentRules.PACE_RANGE_SEC_PER_KM, pace + AssessmentRules.PACE_RANGE_SEC_PER_KM),
            easedByExertion = eased,
            easierGoal = easier(first, axis, target, rules),
        )
    }

    /** "조금 쉽게"(FR-014). [goal]에서 한 칸 더 쉽게 잡고 범위·단위로 맞춘다. 004 첫 사다리 생성도 이 함수로 "조금 쉽게" 목표를 만든다. */
    fun easier(
        goal: Goal,
        axis: Axis,
        targetDistanceMeters: Double?,
        rules: LadderRules,
    ): Goal {
        require(axis != Axis.WEIGHT) { "체중 목표는 달리기 스테이지 사다리 대상이 아니다" }
        return fit(axis, easeOnce(goal, axis, targetDistanceMeters, rules), targetDistanceMeters, rules)
    }

    private fun baseGoal(
        measurement: MeasurementResult,
        axis: Axis,
        target: Double?,
        pace: Double,
    ): Goal =
        when (axis) {
            Axis.DURATION -> {
                Goal(Axis.DURATION, durationMs = (measurement.sustainedMs * AssessmentRules.RECOMMEND_RATIO).roundToLong())
            }

            Axis.DISTANCE -> {
                Goal(axis, distanceMeters = measurement.distanceMeters * AssessmentRules.RECOMMEND_RATIO)
            }

            Axis.WEIGHT -> {
                error("WEIGHT is not a running stage axis")
            }

            Axis.RECORD -> {
                val distance = requireNotNull(target) { "기록 줄이기는 목표 거리가 있어야 한다" }
                val expected = expectedRecord(measurement, pace, distance)
                Goal(Axis.RECORD, distanceMeters = distance, targetTimeMs = (expected * AssessmentRules.RECORD_MARGIN_RATIO).roundToLong())
            }
        }

    // 시간·거리는 증가분만큼 줄이고, 기록 줄이기의 목표 기록은 증가분만큼 늘린 뒤 범위로 맞춘다.
    private fun easeOnce(
        goal: Goal,
        axis: Axis,
        target: Double?,
        rules: LadderRules,
    ): Goal {
        val step = rules.increment(axis).amount
        val eased =
            when (axis) {
                Axis.DURATION -> {
                    goal.copy(durationMs = goal.durationMs?.minus(step))
                }

                Axis.DISTANCE -> {
                    goal.copy(distanceMeters = goal.distanceMeters?.minus(step))
                }

                Axis.RECORD -> {
                    goal.copy(targetTimeMs = goal.targetTimeMs?.plus(step))
                }

                Axis.WEIGHT -> {
                    error("WEIGHT is not a running stage axis")
                }
            }
        return rules.clamp(axis, eased, target)
    }

    // 범위 → 단위 → 범위. 쉽게 잡는 방향으로 맞춘다.
    private fun fit(
        axis: Axis,
        goal: Goal,
        target: Double?,
        rules: LadderRules,
    ): Goal {
        val clamped = rules.clamp(axis, goal, target)
        val rounded =
            when (axis) {
                Axis.DURATION -> {
                    clamped.copy(durationMs = clamped.durationMs?.let { floorTo(it, AssessmentRules.DURATION_UNIT_MS) })
                }

                Axis.DISTANCE -> {
                    clamped.copy(distanceMeters = clamped.distanceMeters?.let { floor(it / UNIT_M) * UNIT_M })
                }

                Axis.WEIGHT -> {
                    error("WEIGHT is not a running stage axis")
                }

                Axis.RECORD -> {
                    clamped.copy(targetTimeMs = clamped.targetTimeMs?.let { ceilTo(it, AssessmentRules.RECORD_UNIT_MS) })
                }
            }
        return rules.clamp(axis, rounded, target)
    }

    private fun reason(
        measurement: MeasurementResult,
        axis: Axis,
        first: Goal,
        target: Double?,
        pace: Double,
        eased: Boolean,
    ): String {
        val base =
            when (axis) {
                Axis.DURATION -> {
                    sustained(AssessmentText.duration(measurement.sustainedMs), AssessmentText.duration(first.durationMs ?: 0))
                }

                Axis.DISTANCE -> {
                    sustained(AssessmentText.distance(measurement.distanceMeters), AssessmentText.distance(first.distanceMeters ?: 0.0))
                }

                Axis.WEIGHT -> {
                    error("WEIGHT is not a running stage axis")
                }

                Axis.RECORD -> {
                    val distance = AssessmentText.distance(target ?: 0.0)
                    AssessmentPhrases
                        .text(AssessmentPhrases.REASON_RECORD)
                        .replace("{distance}", distance)
                        .replace("{을/를}", AssessmentText.eulReul(distance))
                        .replace("{expected}", AssessmentText.duration(expectedRecord(measurement, pace, target ?: 0.0)))
                        .replace("{goal}", AssessmentText.duration(first.targetTimeMs ?: 0))
                }
            }
        return if (eased) "$base. ${AssessmentPhrases.text(AssessmentPhrases.REASON_EASED)}" else base
    }

    private fun sustained(
        measured: String,
        goal: String,
    ): String =
        AssessmentPhrases
            .text(AssessmentPhrases.REASON_SUSTAINED)
            .replace("{measured}", measured)
            .replace("{을/를}", AssessmentText.eulReul(measured))
            .replace("{goal}", goal)

    private fun floorTo(
        value: Long,
        unit: Long,
    ): Long = Math.floorDiv(value, unit) * unit

    private fun ceilTo(
        value: Long,
        unit: Long,
    ): Long = ceil(value.toDouble() / unit).toLong() * unit

    private const val UNIT_M = AssessmentRules.DISTANCE_UNIT_METERS

    // 기록 줄이기 기본값의 예상 기록. 저장된 VDOT 예상 기록([MeasurementResult.estimatedTargetTimeMs])을 먼저 써서 결과 화면과 같은 값을 낸다.
    // 측정이 목표 거리에 닿아 예상 기록이 없을 때만 이전 식(편한 페이스 × 목표 거리)을 쓴다. 추천 전체를 004 JourneyRules로 바꾸는 T097에서 지운다.
    private fun expectedRecord(
        measurement: MeasurementResult,
        paceSecPerKm: Double,
        targetDistanceMeters: Double,
    ): Long = measurement.estimatedTargetTimeMs ?: expectedByPace(paceSecPerKm, targetDistanceMeters)

    private fun expectedByPace(
        paceSecPerKm: Double,
        targetDistanceMeters: Double,
    ): Long = ceil(paceSecPerKm * targetDistanceMeters / 1_000.0 - 1e-6).toLong() * 1_000
}

/** 추천 이유에 넣는 값 표시. 화면 표시와 같은 형식이다. */
internal object AssessmentText {
    /** 16분, 14분 50초, 30초. */
    fun duration(ms: Long): String {
        val totalSeconds = ms / 1_000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return when {
            minutes == 0L -> "${seconds}초"
            seconds == 0L -> "${minutes}분"
            else -> "${minutes}분 ${seconds}초"
        }
    }

    /** 1km 미만은 m, 이상은 끝자리 0을 뗀 km(5km, 2.4km, 1.92km). */
    fun distance(meters: Double): String {
        if (meters < 1_000) return "${meters.toLong()}m"
        val km = BigDecimal(meters / 1_000).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return "${km.toPlainString()}km"
    }

    /** 앞말의 받침에 맞는 목적격 조사. m·km처럼 한글이 아니면 "미터"로 읽어 "를"이다. */
    fun eulReul(word: String): String {
        val last = word.lastOrNull() ?: return "를"
        if (last !in '가'..'힣') return "를"
        return if ((last - '가') % JONGSEONG_COUNT != 0) "을" else "를"
    }

    private const val JONGSEONG_COUNT = 28
}
