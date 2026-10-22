package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.core.fixtures.fatigue.RunBackedFatigueEvaluationRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatigueFinalizerTest {
    private val clock = FatigueScenarios.clock()
    private val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(FatigueScenarios.SEED))
    private val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(FatigueScenarios.SEED))
    private val evaluations = RunBackedFatigueEvaluationRepository(runs)
    private val finalizer = FatigueFinalizerImpl(runs, evaluations, FatigueContextLoader(runs, profiles), clock)

    // 달리는 중 저장된 신호가 [signals]인 종료 기록을 넣는다.
    private suspend fun stored(
        scenario: FatigueScenario,
        signals: List<FatigueSignal>,
    ): RunRecord {
        val run = scenario.run.copy(tracking = scenario.run.tracking.copy(fatigueSignals = signals))
        assertTrue(runs.restore(run) is DomainResult.Success)
        profiles.patch(ProfilePatch(experience = Patch.Set(scenario.profile.experience), birthYear = Patch.Set(scenario.profile.birthYear)))
        return run
    }

    private fun liveSignals(scenario: FatigueScenario) = FatigueEngine.replay(scenario.run, scenario.context()).signals

    private suspend fun saved(run: RunRecord) = runs.observe(run.id).first()!!.tracking

    @Test
    fun `같은 runId로 두 번 불러도 한 번만 쓰고 두 번째는 저장값을 돌려준다`() =
        runTest {
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val run = stored(scenario, liveSignals(scenario))

            val first = finalizer.finish(run.id).getOrNull()!!
            val second = finalizer.finish(run.id).getOrNull()!!

            assertEquals(first, second)
            assertEquals(1, evaluations.saveCount)
            assertEquals(first, saved(run).fatigueEvaluation)
        }

    @Test
    fun `신호 구간의 후반 값을 채우고 판정 요약을 001 필드에 쓴다`() =
        runTest {
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val run = stored(scenario, liveSignals(scenario))

            val evaluation = finalizer.finish(run.id).getOrNull()!!
            val signal = saved(run).fatigueSignals.single()

            assertTrue(evaluation.evaluated)
            assertTrue(evaluation.cadenceAvailable)
            assertTrue(evaluation.gapAvailable)
            assertTrue(evaluation.liveEvaluated)
            assertFalse(evaluation.sensitive)
            assertEquals(clock.now(), evaluation.evaluatedAt)
            assertEquals(160.0, signal.evidence.getValue("laterCadenceSpm"), 0.5)
            assertEquals(403.2, signal.evidence.getValue("laterGapPaceSecPerKm"), 1.0)
        }

    @Test
    fun `열린 신호는 run 종료 시각으로 닫는다`() =
        runTest {
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val open = liveSignals(scenario).map { it.copy(endedAt = null) }
            val run = stored(scenario, open)

            finalizer.finish(run.id)

            assertEquals(run.endedAt, saved(run).fatigueSignals.single().endedAt)
        }

    @Test
    fun `이동 10분 미만이면 TOO_SHORT로 판정하지 않고 신호를 비운다`() =
        runTest {
            val scenario = FatigueScenarios.short9Min()
            val run = stored(scenario, emptyList())

            val evaluation = finalizer.finish(run.id).getOrNull()!!

            assertFalse(evaluation.evaluated)
            assertEquals(FatigueNotEvaluatedReason.TOO_SHORT, evaluation.notEvaluatedReason)
            assertTrue(saved(run).fatigueSignals.isEmpty())
        }

    @Test
    fun `유효한 페이스 창이 없으면 NO_PACE_DATA다`() =
        runTest {
            val scenario = FatigueScenarios.steady()
            // 위치를 하나도 얻지 못한 기록.
            val noRoute = scenario.copy(run = scenario.run.copy(tracking = scenario.run.tracking.copy(routePoints = emptyList())))
            val run = stored(noRoute, emptyList())

            val evaluation = finalizer.finish(run.id).getOrNull()!!

            assertFalse(evaluation.evaluated)
            assertEquals(FatigueNotEvaluatedReason.NO_PACE_DATA, evaluation.notEvaluatedReason)
        }

    @Test
    fun `민감 사유는 출발 맥락에서 가져온다`() =
        runTest {
            val scenario = FatigueScenarios.sensitiveCheckIn()
            val run = stored(scenario, liveSignals(scenario))

            val evaluation = finalizer.finish(run.id).getOrNull()!!

            assertTrue(evaluation.sensitive)
            assertEquals(setOf(SensitiveReason.CHECKIN_FATIGUE), evaluation.sensitiveReasons)
        }

    @Test
    fun `워치만이 아닌 기록은 저장된 신호를 다시 판정하지 않는다`() =
        runTest {
            // 재생하면 신호가 나오는 기록이지만 달리는 중 저장된 신호는 없었다.
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val run = stored(scenario, emptyList())

            finalizer.finish(run.id)

            assertTrue(saved(run).fatigueSignals.isEmpty())
        }

    @Test
    fun `미판정이어도 달리는 중 열린 신호는 닫아서 남긴다`() =
        runTest {
            // 민감 기준이라 이동 9분대에 신호가 열렸지만, 이동 10분이 안 돼 TOO_SHORT다.
            val scenario =
                FatigueScenarios.build("SHORT_SENSITIVE") {
                    checkInFatigue = 4
                    phase(minutes = 8.0, paceSecPerKm = 360.0, cadenceSpm = 172.0)
                    phase(minutes = 1.0 + 50.0 / 60, paceSecPerKm = 403.2, cadenceSpm = 160.0)
                }
            val open = liveSignals(scenario)
            assertEquals(1, open.size)
            val run = stored(scenario, open)

            val evaluation = finalizer.finish(run.id).getOrNull()!!
            val signal = saved(run).fatigueSignals.single()

            assertFalse(evaluation.evaluated)
            assertEquals(FatigueNotEvaluatedReason.TOO_SHORT, evaluation.notEvaluatedReason)
            assertEquals(open.single().id, signal.id)
            assertEquals(run.endedAt, signal.endedAt)
        }
}
