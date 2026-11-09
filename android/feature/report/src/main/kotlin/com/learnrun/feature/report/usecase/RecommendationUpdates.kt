package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.coaching.RecommendationInput
import com.learnrun.core.domain.report.coaching.RecommendationPolicy
import java.time.Instant

/**
 * 결과 화면에서 바꾸는 추천 값(T059, data-model 1절). 저장된 기록을 받아 바뀐 report를 돌려주고, 바꿀 것이 없으면 null이다.
 * 004에 넘기는 값은 없다. 추천은 안내일 뿐이라 001 report 영역의 `recommendation`만 바꾼다(FR-021).
 */
object RecommendationUpdates {
    const val ACKNOWLEDGED = "ACKNOWLEDGED"

    /**
     * 지금 저장된 체감 강도로 추천을 다시 계산한다. 종료 처리와 같은 입력(체크인 피로, 저장된 008 신호, 비율)을 쓴다.
     * 종류가 바뀌면 앞의 "알겠어요"는 다른 추천에 한 응답이라 `userChoice`·`chosenAt`을 비운다. 종류가 같으면 응답을 둔다.
     * 측정(`NONE`)과 추천이 없는 report는 바꾸지 않는다.
     */
    fun recalculated(
        record: RunRecord,
        rules: ReportRules,
        levelGuide: com.learnrun.core.domain.stage.ResultLevelGuide? = null,
    ): Report? {
        val report = record.report ?: return null
        val current = report.recommendation ?: return null
        if (current.kind == RecommendationKind.NONE) return null
        val next =
            RecommendationPolicy.recommend(
                RecommendationInput(
                    kind = record.kind,
                    inRangeTimeRatio = report.inRangeTimeRatio,
                    hasFatigueOrOverload = RecommendationPolicy.hasFatigueOrOverload(record.tracking.fatigueSignals),
                    perceivedExertion = report.perceivedExertion,
                    checkInFatigue = record.checkIn?.fatigue,
                    levelGuide = levelGuide,
                ),
                rules,
            )
        if (next.kind == current.kind && next.reason == current.reason && next.levelGuidance == current.levelGuidance) return null
        val updated = if (next.kind == current.kind) current.copy(reason = next.reason, levelGuidance = next.levelGuidance) else next
        return report.copy(recommendation = updated)
    }

    /**
     * "알겠어요". 이미 응답했거나 보일 추천이 없으면 null이다.
     * 수준 안내가 있는 추천은 버튼 없이 보여서(spec AS8) 응답을 받지 않고, 화면을 떠날 때 `recommendationClosedAt`으로만 확정한다.
     * `userChoice`는 결과 화면의 버튼 표시와 서버 학습 기록이 그대로 옮기는 데만 쓰고, 응답 여부로 다른 동작을 하는 곳은 없다.
     */
    fun acknowledged(
        record: RunRecord,
        at: Instant,
    ): Report? {
        val report = record.report ?: return null
        val current = report.recommendation ?: return null
        if (current.kind == RecommendationKind.NONE || current.userChoice != null || current.levelGuidance != null) return null
        return report.copy(recommendation = current.copy(userChoice = ACKNOWLEDGED, chosenAt = at))
    }
}
