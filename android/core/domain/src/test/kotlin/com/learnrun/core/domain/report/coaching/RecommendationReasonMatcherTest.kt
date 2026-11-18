package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.port.RecommendationReasonText
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** T103·T120: 018 US7 FR-040. 이유를 만들 때 본 추천(또는 결과 수준 안내)과 지금이 같을 때만 이유를 보인다. */
class RecommendationReasonMatcherTest {
    private val maintenance =
        RecommendationReasonText("체감 강도가 높아 같은 단계를 한 번 더 다져요.", RecommendationKind.MAINTENANCE, setOf("RPE_HIGH", "BELOW_THRESHOLD"))
    private val challenge = RecommendationReasonText("97%를 지켰고 피로 신호가 없었어요.", RecommendationKind.CHALLENGE, emptySet())

    @Test
    fun `종류와 사유 집합이 같으면 보인다`() {
        assertTrue(
            RecommendationReasonMatcher.matches(maintenance, recommendation(RecommendationKind.MAINTENANCE, "RPE_HIGH,BELOW_THRESHOLD")),
        )
        assertTrue(RecommendationReasonMatcher.matches(challenge, recommendation(RecommendationKind.CHALLENGE, null)))
    }

    @Test
    fun `사유 순서만 다르면 같은 추천이다`() {
        assertTrue(
            RecommendationReasonMatcher.matches(maintenance, recommendation(RecommendationKind.MAINTENANCE, "BELOW_THRESHOLD, RPE_HIGH")),
        )
    }

    @Test
    fun `체감 강도를 바꿔 사유가 늘거나 종류가 바뀌면 숨긴다`() {
        assertFalse(
            RecommendationReasonMatcher.matches(
                maintenance,
                recommendation(RecommendationKind.MAINTENANCE, "RPE_HIGH,BELOW_THRESHOLD,CHECKIN_FATIGUE_HIGH"),
            ),
        )
        assertFalse(RecommendationReasonMatcher.matches(challenge, recommendation(RecommendationKind.MAINTENANCE, "RPE_HIGH")))
    }

    @Test
    fun `안내 이유는 지금 더 높은 단계 안내가 같은 단계일 때만 보인다`() {
        val level = RecommendationReasonText("오늘 4.32km로 7단계 목표 4.30km를 넘었어요.", RecommendationKind.MAINTENANCE, setOf("NOT_CHALLENGE"), 7)

        assertTrue(RecommendationReasonMatcher.matches(level, guided(LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7))))
        // 사유가 바뀌어도 안내 문구가 같으면 그대로 둔다.
        assertTrue(
            RecommendationReasonMatcher.matches(
                level,
                Recommendation(RecommendationKind.CHALLENGE, null, null, null, LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)),
            ),
        )
        assertFalse(RecommendationReasonMatcher.matches(level, guided(LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 8))))
        assertFalse(RecommendationReasonMatcher.matches(level, guided(LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null))))
        // 체감 강도를 높여 안내가 사라지고 기록 유지 추천만 남으면 숨긴다.
        assertFalse(RecommendationReasonMatcher.matches(level, recommendation(RecommendationKind.MAINTENANCE, "NOT_CHALLENGE")))
    }

    @Test
    fun `지금 추천이 없거나 결과 수준 안내가 붙으면 숨긴다`() {
        assertFalse(RecommendationReasonMatcher.matches(challenge, null))
        assertFalse(
            RecommendationReasonMatcher.matches(
                challenge,
                Recommendation(RecommendationKind.CHALLENGE, null, null, null, LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)),
            ),
        )
    }

    @Test
    fun `서버가 버린 알 수 없는 사유 코드는 비교에서 뺀다`() {
        val unknownOnly = RecommendationReasonText("이번 단계를 한 번 더 다져요.", RecommendationKind.MAINTENANCE, emptySet())

        assertTrue(RecommendationReasonMatcher.matches(unknownOnly, recommendation(RecommendationKind.MAINTENANCE, "KEEP_PACE")))
    }

    private fun recommendation(
        kind: RecommendationKind,
        reason: String?,
    ) = Recommendation(kind, reason, null, null)

    private fun guided(guidance: LevelGuidance) = Recommendation(RecommendationKind.MAINTENANCE, "NOT_CHALLENGE", null, null, guidance)
}
