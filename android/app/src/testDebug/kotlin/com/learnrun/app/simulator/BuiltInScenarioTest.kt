package com.learnrun.app.simulator

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.simulator.result.AssertionEvaluator
import com.learnrun.core.simulator.scenario.Capability
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T033~T036·T053·T054: 기본 시나리오를 실제 엔진으로 재생해 기대 결과(expected.assertions)와 입력 digest를 확인한다.
 * 기대값은 엔진을 돌린 값을 옮긴 것이 아니라 006 규칙에서 정했다. 근거:
 *
 * normal-run(목표 7:00~7:30/km, 25분 유지, 7:15/km로 26분, 오차·바람 없음)
 * - goal-achieved: 이동 26분 ≥ 목표 25분.
 * - no-pause: 페이스가 자동 일시정지 기준(1.5km/h 미만 5초)보다 늘 빠르다.
 * - four-splits: 1,560초 ÷ 435초/km = 3.586km. 기록 split은 1km 구간 3개와 마지막 잔여 구간 1개다(FR-006, SplitCalculator.finish).
 * - split-cues: 안내는 1km를 채운 구간만 한다. 3km는 21:45에 닿아 목표(25:00) 전이라 3번(목표 뒤에는 split 안내를 하지 않는다).
 * - end-by-user: 26:00 저장된 종료 명령 → FinishReason.USER → trackingEndReason USER.
 * - goal-cue-once: 목표 달성 안내는 한 번.
 * - no-fast-cue·no-first-km-cue: 늘 범위 안이라 빠름이 확정되지 않는다.
 *
 * pace-excursion(normal-run에 10:00~12:30 페이스 6:20/km 지정)
 * - no-fast-before-excursion: 10:00 전에는 범위 안.
 * - fast-cues: 6:20/km는 7:00보다 빨라 10초 이어지면 빠름 확정(약 10:1x)에 "조금 빨라요", 빠름이 이어지는 동안 60초마다 다시(11:1x, 12:1x). 12:30 해제로 13:1x 반복 전에 범위로 돌아와 3번.
 * - back-in-range: 빠름에서 범위 안으로 확정될 때 "목표 페이스예요" 한 번.
 * - no-first-km-cue: 빠름 확정은 1km(7:15) 뒤라 처음 1km 문구가 아니다.
 * - no-sway-cue: 페이스 방향 전환이 150초 떨어져 있어 60초 창 안에 두 번 바뀌지 않는다.
 *
 * interval-run(007 기본 구성: 워밍업 5분, 빠른 1분·회복 2분 6회, 쿨다운 3분 = 이동 26분. 빠른 구간 6:45/km, 회복 8:00/km, 그 밖 7:15/km, 27분에 종료)
 * - fourteen-intervals: 구간 1 + 12 + 1 = 14개(IntervalPlanner).
 * - planned-work·finished-work·completed: 일하는 구간 12개를 모두 이동 시간으로 채운다(이동 26분 < 27분).
 * - pre-*·fast·recovery·cooldown: 전환마다 10초 전 예고와 전환 안내를 한 번씩 한다(빠른 6, 회복 6, 쿨다운 1).
 * - done: 쿨다운이 끝나면 "인터벌을 마쳤어요" 한 번(FR-029).
 * - no-goal-cue: 007은 006 목표 달성 안내를 끈다.
 *
 * late-fatigue(normal-run에 15:00부터 5분 동안 페이스 7:15→8:20/km, 케이던스 170→155spm 피로 곡선, 30분에 종료)
 * 008 휴대폰 조건(research 6절): 최근 1분 케이던스 ≤ 기준×0.95 그리고 최근 1분 GAP 페이스 ≥ 기준×1.10이 2분 이어지면 FATIGUE. 기준은 3~8분.
 * - no-signal-before-20min: 케이던스 161.5spm 이하는 17:51, 페이스 478.5초/km 이상은 18:20부터라 1분 평균과 2분 지속을 더하면 21:20 전에는 열리지 않는다.
 * - one-signal·signal-kind: 곡선이 끝값을 유지해 신호는 하나 열린 채 이어진다.
 * - two-causes: 케이던스 하락과 페이스 저하 두 원인(CADENCE_DROP, PACE_SLOWDOWN).
 * 기록의 fatigueSignals는 종료 뒤 008 FatigueFinalizer가 보충하는데 harness는 finalizer를 돌리지 않아 달리는 중 신호만 본다.
 *
 * gps-outage(normal-run에 10:00부터 60초 GPS 끊김. 끊김 중에도 실제 코스 위치는 나아간다)
 * 006 신호 규칙(LocationFilter): 마지막 좋은 점 뒤 10초를 넘으면 SIGNAL_LOST를 열고, 끊긴 뒤 좋은 점 3개째에 복구한다. 끊긴 뒤 첫 점은 새 기준점이라 공백 거리를 메우지 않는다.
 * - no-lost-before-10s·lost-once: 마지막 점은 9:59라 10:10 tick에 한 번 열린다. 10:09까지는 없다.
 * - no-recovery-before-3-fixes·recovered-once: 11:00·11:01·11:02 점 중 세 번째에 한 번 복구한다.
 * - one-gap-segment·gap-segment-kind: 바람·멈춤이 없어 구간 기록은 SIGNAL_LOST 하나뿐이다.
 * - no-pause: 걸음은 끊김과 무관하게 계속 들어와 자동 일시정지하지 않는다.
 *
 * watch-reconnect(휴대폰+워치, 10:00부터 60초 워치 연결 끊김. 끊긴 동안 측정은 이어 가고 재연결 때 밀린 값을 보낸다)
 * 006 케이던스·심박 규칙(CadenceTracker): 휴대폰+워치면 출처는 WATCH로 고정하고 휴대폰 걸음은 쓰지 않는다. 기록은 tick마다 새로 받은 워치 값이 있을 때만 남긴다.
 * - live-heart-rate-gap: tick은 0:01~25:59의 1,559번(26:00은 종료 명령이 먼저)이다. 10:00~10:59 60번은 새 값이 없고,
 *   재연결 때 한꺼번에 온 60개 중 가장 최근 값만 엔진에 남아 1,559 − 60 = 1,499개다. 밀린 값은 013 종료 뒤 보충(WATCH_RETRY)이 채우는데 harness는 돌리지 않는다.
 * - heart-rate-value·heart-rate-source: 기본 심박 150bpm을 워치 실시간 값으로 받는다.
 * 013 수신·중복 제거·보충 경계는 harness가 거치지 않아 watch 기능은 SAMPLE이다.
 *
 * first-assessment(T101, 측정 전 계정의 첫 측정. 목표 30분 DURATION, COMFORTABLE, 7:15/km로 15분 뒤 종료 명령. 기본 6종 집계 밖)
 * 003 측정 정책(AssessmentRunPolicy): 시작 안내를 한 번 하고, 006 목표 달성·km 안내는 끈다. 목표 30분·20초 멈춤 전에 사용자가 끝낸다.
 * - end-by-user·no-pause: 15:00 종료 명령, 늘 달리는 페이스.
 * - start-cue-once: assessment.start 한 번. no-goal-reached·no-stopped-cue·no-split-cue: 15분 < 30분, 멈춤 없음, SPLIT_KM 꺼짐.
 * - 유효 측정: MeasurementCalculator로 이동 15분 ≥ 3분, 거리 약 2.07km ≥ 300m라 valid, 종료 이유 USER.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class BuiltInScenarioTest {
    private fun load(name: String): Scenario {
        val parsed = ScenarioResources.load(name)
        assertTrue("$name: $parsed", parsed is ScenarioParseResult.Valid)
        return (parsed as ScenarioParseResult.Valid).scenario
    }

    private fun verify(name: String) {
        val scenario = load(name)
        val harness = SimulationHarness(scenario).run()
        val result = harness.result()

        assertTrue("$name: 종료 명령으로 끝나야 한다", harness.engine.finished)
        assertEquals("$name 입력 digest", scenario.expected.inputDigest, result.inputDigest)
        val required = scenario.capabilities.filterValues { it == Capability.REQUIRED }.keys
        val outcomes =
            AssertionEvaluator.evaluate(
                scenario.expected.assertions.filter {
                    it.feature in required
                },
                result.toJson(harness.context.startedAt),
            )
        val failed = outcomes.filterNot { it.passed }
        assertTrue("$name 기대 결과 불일치:\n" + failed.joinToString("\n") { "${it.assertion.id}: ${it.message}" }, failed.isEmpty())
    }

    @Test
    fun `normal-run 기대 결과`() = verify("normal-run")

    @Test
    fun `pace-excursion 기대 결과`() = verify("pace-excursion")

    @Test
    fun `interval-run 기대 결과`() = verify("interval-run")

    @Test
    fun `late-fatigue 기대 결과`() = verify("late-fatigue")

    @Test
    fun `gps-outage 기대 결과`() = verify("gps-outage")

    @Test
    fun `watch-reconnect 기대 결과`() = verify("watch-reconnect")

    @Test
    fun `first-assessment 기대 결과와 003 유효 측정`() {
        val scenario = load("first-assessment")
        verify("first-assessment")
        val harness = SimulationHarness(scenario).run()
        val start = (SimulatorStart.record(scenario, harness.runId, SimulationHarness.USER_ID) as DomainResult.Success).value
        val record = start.copy(tracking = harness.store.finished.single())

        val measurement = MeasurementCalculator.compute(record, AssessmentPlanFactory.fromStart(record.goalSnapshot, record.start))

        assertTrue("$measurement", measurement.valid)
        assertEquals(MeasurementEndReason.USER, measurement.endReason)
        assertEquals(15 * 60_000L, measurement.sustainedMs)
    }

    @Test
    fun `첫 측정 시나리오는 기본 6종 집계에 들어가지 않는다`() {
        assertTrue("first-assessment" !in ScenarioResources.NAMES)
        assertTrue("first-assessment" in ScenarioResources.available())
    }
}
