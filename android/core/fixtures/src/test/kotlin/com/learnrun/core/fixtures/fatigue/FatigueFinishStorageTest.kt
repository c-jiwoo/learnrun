package com.learnrun.core.fixtures.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatigueFinishStorageTest {
    @Test
    fun `fixture 종료도 008 신호 보존과 최신 동일 id 우선 규칙을 따른다`() =
        runTest {
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val latest =
                FatigueEngine
                    .replay(scenario.run, scenario.context())
                    .signals
                    .first()
                    .copy(spoken = true)
            val extra = latest.copy(id = SeededIdGenerator(99).newId())
            listOf(emptyList(), listOf(latest.copy(spoken = false), extra)).forEach { incoming ->
                val runs = InMemoryRunRepository(FatigueScenarios.OWNER, FatigueScenarios.clock(), SeededIdGenerator(1))
                val inProgress = scenario.run.copy(tracking = Tracking.empty(), report = null, supplementedGroups = emptySet())
                assertTrue(runs.restore(inProgress) is DomainResult.Success)
                assertTrue(runs.appendFatigueSignals(inProgress.id, listOf(latest)) is DomainResult.Success)
                val result = TrackingResult(scenario.run.tracking.copy(fatigueSignals = incoming))
                assertEquals(DomainResult.Success(Unit), runs.finish(inProgress.id, result))
                val saved = runs.observe(inProgress.id).first()!!.tracking
                val signals = saved.fatigueSignals.associateBy { it.id }
                assertEquals(latest, signals[latest.id])
                assertEquals(if (incoming.isEmpty()) 1 else 2, signals.size)
                if (incoming.isNotEmpty()) assertEquals(extra, signals[extra.id])
                assertEquals(result.tracking.distanceMeters, saved.distanceMeters)
            }
        }
}
