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

    // 1단계(10:00) 기록 유지를 빠른 쪽 경계 × 0.92(6:26.4/km)로 15분 쉬지 않고 달렸다. 빠른 쪽은 판정하지 않아 범위 안 100%로 통과하고,
    // 같은 여정에서 15분 이하인 가장 높은 단계는 8단계라 "오늘 기록이면 8단계도 깰 수 있어요"가 추천 자리에 들어간다(009 FR-044).
    // 페이스를 빠르게 둔 것은 늘리기 여정(고정 시간 안 거리) 계정에서도 높은 단계 거리에 닿게 하려는 것이다(아래 늘리기 여정 테스트).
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

    /**
     * Z플립3 테스트 계정과 같은 늘리기 여정(고정 30분, 30단계, 1단계 3,590m, 범위 8:06.4~8:36.4/km) 1단계에서
     * result-level-up을 지금 계정 상태로 맞춰 달린다. 45분을 7:27.5/km(빠른 쪽 경계 × 0.92)로 달려 처음 30분 거리 약 4.02km가
     * 1단계 목표를 넘어 통과하고, 같은 여정의 더 높은 단계 거리에도 닿는다.
     */
    @Test
    fun `늘리기 여정 계정에서도 더 높은 단계 안내`() {
        val account = ExtendAccount.scenario(ScenarioResources.load("result-level-up").valid())
        // 실기기 계정과 같은 단계 거리다.
        assertEquals(listOf(3_590.0, 3_720.0, 3_850.0, 3_970.0), (1..4).map(account::stageDistance))
        val result = ResultOutcomeEvaluator.evaluate(account.scenario)

        assertEquals(true, result.passed)
        assertEquals(ResultLevelKind.CAN_CLEAR_HIGHER, result.level.kind)
        val stage = result.level.levelStageNumber!!
        // 30분 거리 약 4.02km로 4단계(3,970m)까지 닿는다.
        assertEquals(4, stage)
        // 처음 30분 거리로 닿는 가장 높은 단계다.
        assertEquals(account.highestStageWithin(result.level.basis!!.distanceMeters!!), stage)
        assertEquals(LevelGuidanceKind.CAN_CLEAR_HIGHER, result.recommendation.levelGuidance!!.kind)
    }

    /**
     * 같은 늘리기 여정 1단계(30분 안 3,590m)에서 result-pass를 달린다. 범위 가운데(8:21.4/km)가 곧 목표 거리 페이스라
     * 가운데로 달리면 측정 손실만큼 3,586m처럼 몇 m 모자라 실패했다(Jira S15P31E104-506). 목표 거리 페이스보다 2% 빠른
     * 8:11.4/km로 달려 처음 30분 거리가 목표를 넘고 범위 안 100%로 통과한다.
     */
    @Test
    fun `늘리기 여정 계정에서도 통과`() {
        val account = ExtendAccount.scenario(ScenarioResources.load("result-pass").valid())
        val result = ResultOutcomeEvaluator.evaluate(account.scenario)

        assertEquals(491.4, account.scenario.runner.basePaceSecPerKm, 0.0)
        assertEquals(true, result.passed)
        assertEquals(1.0, result.inRangeTimeRatio!!, 0.0)
        assertTrue("${result.level.basis}", result.level.basis!!.distanceMeters!! >= 3_590.0)
    }

    // 같은 계정에서 실패 계열은 페이스가 빨라져도 그대로 실패하고, 짧은 기록은 판정 없이 저장 여부를 묻는다.
    // 실패는 고정 시간 30분의 0.8배(24분)에서 멈춰 고정 시간 거리를 재지 못하기 때문이다.
    @Test
    fun `늘리기 여정 계정에서 실패와 짧은 기록은 그대로다`() {
        val fail = ResultOutcomeEvaluator.evaluate(ExtendAccount.scenario(ScenarioResources.load("result-fail").valid()).scenario)
        assertEquals(false, fail.passed)
        assertEquals(1_440_000L, fail.movingMs)

        val short = ResultOutcomeEvaluator.evaluate(ExtendAccount.scenario(ScenarioResources.load("result-short").valid()).scenario)
        assertNull(short.passed)
        assertTrue(short.heldAsShort)
    }

    // 계정 목표 30분·범위 6:00~6:30이면 result-pass는 36분이다. 코스 끝에 닿아 멈추지 않고 끝까지 달려 예상 거리와 같다.
    @Test
    fun `30분 계정으로 맞춘 시나리오를 끝까지 달린다`() {
        val scenario = ScenarioResources.load("result-pass").valid()
        val applied =
            com.learnrun.core.simulator.scenario.OutcomeScaling
                .apply(
                    scenario,
                    com.learnrun.core.domain.model
                        .Goal(com.learnrun.core.domain.model.Axis.DURATION, durationMs = 1_800_000),
                    com.learnrun.core.domain.model
                        .PaceRange(360.0, 390.0),
                )!!
                .scenario
        val harness = SimulationHarness(applied).run()
        val tracking = harness.store.finished.single()

        assertTrue(harness.engine.finished)
        assertEquals(2_160_000L, tracking.movingMs)
        // 36분 × 6:15/km = 5.76km. 트랙 곡선 보간 오차만 받아 준다.
        assertEquals(5_760.0, tracking.distanceMeters, 5_760.0 * 0.01)
        assertTrue(tracking.pauses.isEmpty())
        // 마지막 1분도 같은 페이스로 달렸다(코스 끝에서 멈추면 0이 된다).
        val lastKm = tracking.splits.last { it.distanceMeters >= 999.0 }
        assertEquals(375.0, lastKm.paceSecPerKm!!, 5.0)
    }

    private fun ScenarioParseResult.valid() = (this as ScenarioParseResult.Valid).scenario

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
