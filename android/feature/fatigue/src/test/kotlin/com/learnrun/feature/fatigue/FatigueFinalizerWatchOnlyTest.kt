package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.core.fixtures.fatigue.RunBackedFatigueEvaluationRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatigueFinalizerWatchOnlyTest {
    @Test
    fun `워치만 기록은 종료 재생으로 신호를 저장하고 음성 기록은 만들지 않는다`() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8008L)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.watchOnly()
            runs.restore(scenario.run)
            // 프로필이 없으면 기본 상한 171을 쓰므로 180bpm으로 만든다.
            runs.restore(
                scenario.run.copy(
                    tracking =
                        scenario.run.tracking.copy(
                            heartRateSamples =
                                scenario.run.tracking.heartRateSamples!!
                                    .map { it.copy(bpm = 180) },
                        ),
                ),
            )
            val evaluations = RunBackedFatigueEvaluationRepository(runs)
            val finalizer = FatigueFinalizerImpl(runs, evaluations, FatigueContextLoader(runs, profiles), clock)
            val evaluation = finalizer.finish(scenario.run.id).getOrNull()!!
            val tracking = runs.observe(scenario.run.id).first()!!.tracking
            assertFalse(evaluation.liveEvaluated)
            assertTrue(tracking.fatigueSignals.any { it.kind == FatigueSignalKind.OVERLOAD })
            assertTrue(tracking.voiceLogs.isEmpty())
            assertTrue(tracking.fatigueSignals.none { it.spoken })
            assertEquals(evaluation, finalizer.finish(scenario.run.id).getOrNull())
            assertEquals(1, evaluations.saveCount)
        }
}
