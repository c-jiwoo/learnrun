package com.learnrun.app.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// S15P31E104-683: 홈 → 러닝 준비는 스테이지 출발과 잠긴 홈 "측정 시작"이 같은 겹치지 않는 전환을 쓴다.
class HomePreRunTransitionTest {
    @Test
    fun `홈에서 러닝 준비로 갈 때 겹치지 않는 전환을 쓴다`() {
        assertTrue(LearnRunRoutes.fadesThrough(LearnRunRoutes.STAGE, LearnRunRoutes.FIRST_ASSESSMENT_START))
        assertTrue(LearnRunRoutes.fadesThrough(LearnRunRoutes.STAGE, LearnRunRoutes.STAGE_RUN_START))
    }

    @Test
    fun `뒤로 가기와 다른 화면 이동은 그대로 crossfade다`() {
        assertFalse(LearnRunRoutes.fadesThrough(LearnRunRoutes.FIRST_ASSESSMENT_START, LearnRunRoutes.STAGE))
        assertFalse(LearnRunRoutes.fadesThrough(LearnRunRoutes.STAGE, LearnRunRoutes.NEXT_GOAL))
        assertFalse(LearnRunRoutes.fadesThrough(LearnRunRoutes.SETTINGS, LearnRunRoutes.FIRST_ASSESSMENT_START))
    }
}
