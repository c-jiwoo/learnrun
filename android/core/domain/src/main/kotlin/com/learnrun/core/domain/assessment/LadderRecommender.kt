package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.LadderRecommendation
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 첫 여정 추천(FR-011~013, research R8). 1단계 목표·여정 종류·페이스 범위·중간 목표 후보는 004 [JourneyRules.firstJourney]가 만들고,
 * 003은 그 [JourneyPreview]에 이유 한 줄을 붙여 [LadderRecommendation]으로 옮기기만 한다. 같은 입력이면 같은 출력이다(SC-002).
 * VDOT·0.9 환산·걷기 판별·상한·세계 기록은 004가 계산하고 여기서 다시 하지 않는다. 체감 강도는 입력으로 받지 않는다.
 */
object LadderRecommender {
    /** [computation]은 측정 run으로 다시 계산한 값이다. 처음 달려요 측정이면 가장 긴 연속 달리기를 004에 넘긴다. */
    fun recommend(
        measurement: MeasurementResult,
        computation: MeasurementComputation,
        target: ProfileStageTarget,
        rules: JourneyRules,
    ): LadderRecommendation {
        require(measurement.valid) { "무효 측정으로는 추천하지 않는다" }
        val preview = rules.firstJourney(measurement, target, longestContinuous(computation))
        return wrap(preview, measurement, computation)
    }

    /** 004 미리보기에 이유 한 줄을 붙인다. 재측정 새 여정 제안(`ReassessmentEvaluator`)도 같이 쓴다. */
    fun wrap(
        preview: JourneyPreview,
        measurement: MeasurementResult,
        computation: MeasurementComputation,
    ): LadderRecommendation =
        LadderRecommendation(
            kind = preview.kind,
            fixedValue = preview.fixedGoal,
            finalTarget = preview.finalTarget,
            firstGoal = preview.firstStageGoal,
            reason = reason(preview, measurement, longestContinuous(computation)),
            pace = preview.firstPaceRange,
            intermediateOptions = preview.intermediateOptions,
            defaultIntermediate = preview.defaultIntermediate,
        )

    /** 처음 달려요 측정의 가장 긴 연속 달리기. 그 밖의 측정이나 값이 없으면 null이다. 001 `selectLadder`에도 이 값을 넘긴다. */
    fun longestContinuous(computation: MeasurementComputation): ContinuousSegment? {
        val durationMs = computation.longestRunMs ?: return null
        val meters = computation.longestRunMeters ?: return null
        return ContinuousSegment(durationMs, meters).takeIf { durationMs > 0 && meters > 0 }
    }

    // 늘리기·줄이기: "4km를 26분에 달렸으니 10km 75분 59초부터 시작해요"
    // 버티기: "9분을 쉬지 않고 달렸으니 8분부터 늘려 가요". 처음 달려요는 가장 긴 연속 달리기를 측정값으로 쓴다.
    private fun reason(
        preview: JourneyPreview,
        measurement: MeasurementResult,
        longest: ContinuousSegment?,
    ): String {
        val goal = goalText(preview)
        return when (preview.kind) {
            JourneyKind.HOLD -> {
                val durationMs = longest?.durationMs ?: measurement.sustainedMs
                val meters = longest?.distanceMeters ?: measurement.distanceMeters
                val measured = if (preview.fixedDurationMs != null) AssessmentText.duration(durationMs) else AssessmentText.distance(meters)
                AssessmentPhrases
                    .text(AssessmentPhrases.REASON_HOLD)
                    .replace("{measured}", measured)
                    .replace("{을/를}", AssessmentText.eulReul(measured))
                    .replace("{goal}", goal)
            }

            JourneyKind.EXTEND, JourneyKind.REDUCE -> {
                val distance = AssessmentText.distance(measurement.distanceMeters)
                AssessmentPhrases
                    .text(AssessmentPhrases.REASON_MEASURED)
                    .replace("{distance}", distance)
                    .replace("{을/를}", AssessmentText.eulReul(distance))
                    .replace("{duration}", AssessmentText.duration(measurement.sustainedMs))
                    .replace("{goal}", goal)
            }
        }
    }

    // 늘리기 "30분 동안 3.97km", 줄이기 "10km 75분 59초", 버티기 "8분" 또는 "800m".
    private fun goalText(preview: JourneyPreview): String {
        val first = preview.firstStageGoal
        return when (preview.kind) {
            JourneyKind.EXTEND -> {
                "${AssessmentText.duration(preview.fixedDurationMs ?: 0)} 동안 ${AssessmentText.distance(first.distanceMeters ?: 0.0)}"
            }

            JourneyKind.REDUCE -> {
                "${AssessmentText.distance(preview.targetDistanceMeters ?: 0.0)} ${AssessmentText.duration(first.targetTimeMs ?: 0)}"
            }

            JourneyKind.HOLD -> {
                first.durationMs?.let { AssessmentText.duration(it) } ?: AssessmentText.distance(first.distanceMeters ?: 0.0)
            }
        }
    }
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
