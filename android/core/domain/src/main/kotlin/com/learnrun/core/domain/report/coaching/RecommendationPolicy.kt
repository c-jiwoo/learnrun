package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.stage.ResultLevelKind

/**
 * 추천 계산 입력.
 * - [hasFatigueOrOverload]: 저장된 `fatigueSignals`에 `FATIGUE`·`OVERLOAD`가 하나라도 있는지([RecommendationPolicy.hasFatigueOrOverload]).
 *   달리는 중 값이 필요하면 008 `FatigueSignalSource.observe(runId).value.hasFatigueOrOverload`와 같은 값이다.
 * - [perceivedExertion]: 결과 화면에서 고른 체감 강도 1~5. 고르기 전이면 null.
 * - [checkInFatigue]: 출발 전 체크인(001 `RunRecord.checkIn.fatigue`) 1~5. 체크인이 없으면 null.
 */
data class RecommendationInput(
    val kind: RunKind,
    val inRangeTimeRatio: Double?,
    val hasFatigueOrOverload: Boolean,
    val perceivedExertion: Int?,
    val checkInFatigue: Int?,
    val levelGuide: ResultLevelGuide? = null,
)

/** 001 `Recommendation.reason`에 쉼표로 잇는 억제 사유. 선언 순서대로 잇는다(data-model 1절). */
enum class RecommendationReason {
    FATIGUE_SIGNAL,
    RPE_HIGH,
    CHECKIN_FATIGUE_HIGH,
    BELOW_THRESHOLD,
    NOT_CHALLENGE,
}

/**
 * 다음 달리기 추천(FR-019·FR-020, SC-004, research 9절).
 * - 측정 → `NONE`(추천 대신 003 결과를 보여 준다).
 * - 기록 도전이고 비율 ≥ `challengeRecommendRatio`(0.95)이며 억제 사유가 없을 때만 `CHALLENGE`.
 * - 그 밖에는 `MAINTENANCE`이고 [RecommendationReason]을 `,`로 이어 `reason`에 남긴다.
 *
 * 추천은 안내일 뿐이라 004에 넘기지 않고, `userChoice`·`chosenAt`은 사용자가 "알겠어요"를 누를 때만 채운다.
 * 결과 화면은 체감 강도를 고를 때마다 다시 부르고, `recommendationClosedAt` 뒤로는 부르지 않는다.
 */
object RecommendationPolicy {
    fun recommend(
        input: RecommendationInput,
        rules: ReportRules = ReportRules(),
    ): Recommendation {
        if (input.kind == RunKind.ASSESSMENT) return Recommendation(RecommendationKind.NONE, null, null, null)
        val reasons = reasons(input, rules)
        val suppressed =
            reasons.any {
                it == RecommendationReason.FATIGUE_SIGNAL || it == RecommendationReason.RPE_HIGH ||
                    it == RecommendationReason.CHECKIN_FATIGUE_HIGH
            }
        val guide =
            input.levelGuide
                ?.takeIf {
                    it.kind == ResultLevelKind.CAN_CLEAR_HIGHER || (it.kind == ResultLevelKind.TRY_AGAIN && input.kind == RunKind.CHALLENGE)
                }?.toLevelGuidance()
        if (!suppressed && guide != null) return Recommendation(RecommendationKind.CHALLENGE, null, null, null, guide)
        val kind = if (reasons.isEmpty()) RecommendationKind.CHALLENGE else RecommendationKind.MAINTENANCE
        return Recommendation(kind, reasons.takeIf { it.isNotEmpty() }?.joinToString(","), null, null)
    }

    /** 저장된 신호로 008 RP-04 값을 만든다. 심박 드리프트(`DRIFT`)만 있으면 억제하지 않는다. */
    fun hasFatigueOrOverload(signals: List<FatigueSignal>): Boolean =
        signals.any { it.kind == FatigueSignalKind.FATIGUE || it.kind == FatigueSignalKind.OVERLOAD }

    private fun reasons(
        input: RecommendationInput,
        rules: ReportRules,
    ): List<RecommendationReason> =
        buildList {
            if (input.hasFatigueOrOverload) add(RecommendationReason.FATIGUE_SIGNAL)
            if (input.perceivedExertion != null && input.perceivedExertion >= rules.suppressRpeMin) add(RecommendationReason.RPE_HIGH)
            if (input.checkInFatigue != null && input.checkInFatigue >= rules.suppressCheckInFatigueMin) {
                add(RecommendationReason.CHECKIN_FATIGUE_HIGH)
            }
            if (input.kind == RunKind.CHALLENGE) {
                val ratio = input.inRangeTimeRatio
                if (ratio == null || ratio < rules.challengeRecommendRatio) add(RecommendationReason.BELOW_THRESHOLD)
            } else {
                add(RecommendationReason.NOT_CHALLENGE)
            }
        }
}
