package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.port.RecommendationReasonText

/**
 * 018 US7 FR-040: AI 추천 이유는 이유를 만들 때 본 추천과 지금 화면 추천이 같을 때만 보인다. 결과 화면에서 체감 강도를 나중에 골라 추천이 다시
 * 계산되면(009 FR-044) 종류나 억제 사유가 바뀌어 이유를 숨긴다. 결과 수준 안내가 붙은 추천은 이 phase에서 이유를 붙이지 않는다.
 */
object RecommendationReasonMatcher {
    private val KNOWN = RecommendationReason.entries.map { it.name }.toSet()

    fun matches(
        reason: RecommendationReasonText,
        current: Recommendation?,
    ): Boolean {
        if (current == null || current.levelGuidance != null) return false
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
