package com.learnrun.app.simulator

import com.learnrun.app.simulator.ResultOutcomeEvaluator.Outcome
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.stage.ResultLevelKind
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T128: 결과별 시나리오 10종(FR-039)을 시나리오 초기 상태로 돌리면 결과 화면이 경우마다 다른 판정·고칠 점·추천을 보인다.
 * 값은 009 규칙(report-rules.json)과 004 여정 규칙에서 정했다. 초기 상태는 두 가지다.
 * - 9:00 → 10:00 버티기 여정(4단계, 9:00·9:20·9:40·10:00). 기록 유지는 마지막 4단계(10:00)라 더 높은 단계가 없고,
 *   기록 도전은 3단계(9:40)에서 4단계(10:00)에 도전한다.
 * - result-level-up만 10:00 → 30:00 버티기 여정 1단계(10:00)다. 1단계 뒤 칸은 약 6%씩 커진다.
 * 범위는 7:00~7:30/km다. 009는 느린 쪽 경계(+5초 여유)만 판정에 써서 범위보다 빠른 러닝도 범위 안으로 센다(FR-001).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ResultOutcomeScenarioTest {
    private fun outcome(name: String): Outcome {
        val parsed = ScenarioResources.load(name)
        assertTrue("$name: $parsed", parsed is ScenarioParseResult.Valid)
        return ResultOutcomeEvaluator.evaluate((parsed as ScenarioParseResult.Valid).scenario)
    }

    private fun Outcome.assertMaintenanceNext() {
        assertEquals(RecommendationKind.MAINTENANCE, recommendation.kind)
        assertNull(recommendation.levelGuidance)
        assertEquals(ResultLevelKind.NONE, level.kind)
    }

    // 7:15/km로 12분. 목표 10분을 채우고 범위 안 100%라 통과다. 마지막 단계라 더 높은 단계 안내 없이 기록 유지를 권한다.
    @Test
    fun `통과`() {
        val result = outcome("result-pass")
        assertEquals(true, result.passed)
        assertEquals(1.0, result.inRangeTimeRatio!!, 0.0)
        assertEquals(ImprovementKind.NONE, result.improvement)
        result.assertMaintenanceNext()
        assertEquals("NOT_CHALLENGE", result.recommendation.reason)
    }

    // 8분에 멈춰 목표를 채우지 못했다. 페이스는 범위 안이라 고칠 점은 없다.
    @Test
    fun `실패`() {
        val result = outcome("result-fail")
        assertEquals(false, result.passed)
        assertEquals(1.0, result.inRangeTimeRatio!!, 0.0)
        assertEquals(480_000L, result.movingMs)
        assertEquals(ImprovementKind.NONE, result.improvement)
        result.assertMaintenanceNext()
    }

    // 1km 구간이 7:14·5:36이라 변동계수 0.127 ≥ 0.08이고, 빠른 쪽은 판정하지 않아 통과한다. 고칠 점은 VARIATION이다.
    @Test
    fun `통과 + 페이스 흔들림`() {
        val result = outcome("result-pass-swing")
        assertEquals(true, result.passed)
        assertTrue("${result.splitPaceCv}", result.splitPaceCv!! >= 0.08)
        assertEquals(ImprovementKind.VARIATION, result.improvement)
        result.assertMaintenanceNext()
    }

    // 6:18/km(빠른 쪽 경계보다 10% 빠름). 통과지만 판정 시간 전부가 빠른 쪽 경계 − 15초보다 빨라 고칠 점은 FAST다.
    @Test
    fun `오버페이스`() {
        val result = outcome("result-overpace")
        assertEquals(true, result.passed)
        assertEquals(ImprovementKind.FAST, result.improvement)
        result.assertMaintenanceNext()
    }

    // 8:15/km(느린 쪽 경계보다 10% 느림). 범위 안 0%이고 5분 평균이 느린 쪽 + 30초를 넘어 깊이 가드에도 걸린다. 고칠 점은 SLOW다.
    @Test
    fun `너무 느림`() {
        val result = outcome("result-too-slow")
        assertEquals(false, result.passed)
        assertEquals(0.0, result.inRangeTimeRatio!!, 0.0)
        assertEquals(ImprovementKind.SLOW, result.improvement)
        result.assertMaintenanceNext()
    }

    // 늘 느린 쪽 경계 안이라 통과하고, 10:30에 연 008 FATIGUE 신호가 고칠 점 1순위다. 피로 신호가 있어 도전을 권하지 않는다.
    @Test
    fun `후반 피로`() {
        val result = outcome("result-late-fatigue")
        assertEquals(true, result.passed)
        assertEquals(1, result.fatigueSignals)
        assertEquals(ImprovementKind.FATIGUE, result.improvement)
        result.assertMaintenanceNext()
        assertTrue(result.recommendation.reason!!.contains("FATIGUE_SIGNAL"))
    }

    // 4단계(10:00) 도전을 12분 범위 안으로 통과했다. 비율 100% ≥ 95%이고 억제 사유가 없어 다음에도 도전을 권한다.
    // 새 현재 단계가 여정 마지막이라 더 높은 단계 안내는 없다.
    @Test
    fun `기록 도전 통과`() {
        val result = outcome("result-challenge-pass")
        assertEquals(true, result.passed)
        assertEquals(RecommendationKind.CHALLENGE, result.recommendation.kind)
        assertNull(result.recommendation.reason)
        assertNull(result.recommendation.levelGuidance)
        assertEquals(ResultLevelKind.NONE, result.level.kind)
    }

    // 도전 목표 10분의 0.8배(8분)에서 멈췄다. 범위 판정은 통과했지만 8분은 1단계(9:00)에도 못 미쳐 "다시 도전해 볼까요?"다.
    @Test
    fun `기록 도전 실패`() {
        val result = outcome("result-challenge-fail")
        assertEquals(false, result.passed)
        assertEquals(ResultLevelKind.TRY_AGAIN, result.level.kind)
        assertEquals(LevelGuidanceKind.TRY_AGAIN, result.recommendation.levelGuidance!!.kind)
    }

    // 1단계(10:00) 기록 유지를 15분 쉬지 않고 범위 안으로 달렸다. 같은 여정에서 15분 이하인 가장 높은 단계는 8단계라
    // "오늘 기록이면 8단계도 깰 수 있어요"가 추천 자리에 들어간다(009 FR-044).
    @Test
    fun `더 높은 단계 안내`() {
        val result = outcome("result-level-up")
        assertEquals(true, result.passed)
        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, result.level.kind)
        assertEquals(8, result.level.levelStageNumber)
        assertEquals(LevelGuidanceKind.CAN_CLEAR_HIGHER, result.recommendation.levelGuidance!!.kind)
        assertEquals(8, result.recommendation.levelGuidance!!.stageNumber)
        assertEquals(900_000L, result.level.basis!!.durationMs)
    }

    // 2:30·0.34km라 0.5km·3분보다 짧고 목표를 채우지 않았다. 통과를 판정하지 않고 저장 여부를 묻도록 전송을 보류한다(009 FR-006).
    @Test
    fun `짧은 기록`() {
        val result = outcome("result-short")
        assertNull(result.passed)
        assertEquals(JudgementSkippedReason.TOO_SHORT, result.skipped)
        assertNull(result.inRangeTimeRatio)
        assertTrue(result.heldAsShort)
        assertFalse(result.level.kind == ResultLevelKind.CAN_CLEAR_HIGHER)
    }
}
