package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.port.RecommendationReasonText

/**
 * 018 US7 FR-040: AI 추천 이유는 이유를 만들 때 본 추천과 지금 화면 추천이 같을 때만 보인다. 결과 화면에서 체감 강도를 나중에 골라 추천이 다시
 * 계산되면(009 FR-044) 종류나 억제 사유가 바뀌어 이유를 숨긴다.
 *
 * 결과 수준 안내가 붙은 추천은 화면이 추천 문구 대신 안내 문구를 보이므로, 안내 이유(018 T120)만 붙인다. 지금 안내가 더 높은 단계 안내이고
 * 이유를 만들 때 본 안내 단계와 같아야 한다. 억제 사유는 보지 않는다(안내 문구가 추천 사유를 말하지 않는다).
 */
object RecommendationReasonMatcher {
    private val KNOWN = RecommendationReason.entries.map { it.name }.toSet()

    fun matches(
        reason: RecommendationReasonText,
        current: Recommendation?,
    ): Boolean {
        if (current == null) return false
        val guidance = current.levelGuidance
        if (guidance != null) {
            return guidance.kind == LevelGuidanceKind.CAN_CLEAR_HIGHER &&
                guidance.stageNumber != null &&
                guidance.stageNumber == reason.basisLevelStage
        }
        if (reason.basisLevelStage != null) return false
        if (current.kind != reason.basisKind) return false
        return reasons(current.reason) == reason.basisReasons
    }

    /** 앱이 쉼표로 이은 사유 문자열을 서버와 같이 알려진 코드 집합으로 읽는다. */
    private fun reasons(value: String?): Set<String> =
        value
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it in KNOWN }
            ?.toSet()
            .orEmpty()
}
