package com.learnrun.feature.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.feature.report.ResultFixtures.record
import com.learnrun.feature.report.ResultFixtures.report
import com.learnrun.feature.report.usecase.RecommendationUpdates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

// T059·T128: "알겠어요"는 수준 안내가 없는 추천에만 쓴다.
class RecommendationUpdatesTest {
    private val at = Instant.parse("2026-10-20T06:40:00Z")

    private fun challenge(guidance: LevelGuidance?) =
        record(
            kind = RunKind.CHALLENGE,
            axis = Axis.RECORD,
            report = report(ratio = 0.97, recommendation = RecommendationKind.CHALLENGE),
            judgement = JudgementStatus.PASSED,
        ).let { base ->
            val report = base.report!!
            base.copy(report = report.copy(recommendation = report.recommendation!!.copy(levelGuidance = guidance)))
        }

    @Test
    fun `안내가 없는 추천은 알겠어요를 저장한다`() {
        val updated = RecommendationUpdates.acknowledged(challenge(null), at)!!.recommendation!!

        assertEquals(RecommendationUpdates.ACKNOWLEDGED, updated.userChoice)
        assertEquals(at, updated.chosenAt)
    }

    @Test
    fun `수준 안내 추천은 버튼이 없어 알겠어요를 저장하지 않는다`() {
        // 안내는 버튼 없이 보이고(spec AS8), 화면을 떠날 때 recommendationClosedAt으로만 확정한다.
        // 확정 뒤 재계산하지 않는 것은 RecommendationTest가 확인한다.
        assertNull(RecommendationUpdates.acknowledged(challenge(LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)), at))
    }
}
