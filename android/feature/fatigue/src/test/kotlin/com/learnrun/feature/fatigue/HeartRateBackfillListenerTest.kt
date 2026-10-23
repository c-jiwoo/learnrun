package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.core.fixtures.fatigue.RunBackedFatigueEvaluationRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HeartRateBackfillListenerTest {
    @Test
    fun `짧은 워치 기록에 심박을 보충해도 미판정과 빈 드리프트를 저장한다`() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8008)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val base =
                FatigueScenarios.build("SHORT_WATCH_BACKFILL") {
                    phase(4.0, 360.0, 172.0, 180)
                    phase(4.0, 360.0, 172.0, 198)
                }
            val run = base.run.copy(mode = RunMode.WATCH, tracking = base.run.tracking.copy(heartRateSamples = null))
            runs.restore(run)
            val contexts = FatigueContextLoader(runs, profiles)
            FatigueFinalizerImpl(runs, RunBackedFatigueEvaluationRepository(runs), contexts, clock).finish(run.id)
            val before = runs.observe(run.id).first()!!
            runs.restore(
                before.copy(
                    tracking =
                        before.tracking.copy(
                            heartRateSamples =
                                base.run.tracking.heartRateSamples!!
                                    .map { it.copy(source = HeartRateSource.HEALTH_CONNECT) },
                        ),
                ),
            )
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = kotlinx.coroutines.flow.emptyFlow<RunId>()

                    override suspend fun notifyStored(runId: RunId) = Unit
                }
            val listener = HeartRateBackfillListener(notifications, runs, contexts, backgroundScope)
            assertEquals(Unit, listener.recompute(run.id).getOrNull())
            val after = runs.observe(run.id).first()!!.tracking
            val evaluation = after.fatigueEvaluation!!
            assertEquals(false, evaluation.evaluated)
            assertEquals(FatigueNotEvaluatedReason.TOO_SHORT, evaluation.notEvaluatedReason)
            assertNull(evaluation.decouplingPct)
            assertNull(evaluation.driftDetected)
            assertEquals(480_000L, evaluation.overloadTotalMs)
            assertEquals(before.tracking.fatigueSignals, after.fatigueSignals)
            assertEquals(before.tracking.voiceLogs, after.voiceLogs)
            assertEquals(before.tracking.fatigueEvaluation!!.evaluatedAt, evaluation.evaluatedAt)
        }

    @Test
    fun `보충 알림 두 번에도 신호 음성 진행 수치와 비심박 요약은 그대로다`() =
        runTest(UnconfinedTestDispatcher()) {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8008)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val drift = FatigueScenarios.hrDrift()
            val scenario = drift.copy(run = drift.run.copy(mode = RunMode.WATCH))
            val noHr = scenario.run.copy(tracking = scenario.run.tracking.copy(heartRateSamples = null))
            runs.restore(noHr)
            val contexts = FatigueContextLoader(runs, profiles)
            val finalizer = FatigueFinalizerImpl(runs, RunBackedFatigueEvaluationRepository(runs), contexts, clock)
            finalizer.finish(noHr.id)
            val before = runs.observe(noHr.id).first()!!
            assertNull(before.tracking.fatigueEvaluation!!.decouplingPct)
            runs.restore(
                before.copy(
                    tracking =
                        before.tracking.copy(
                            heartRateSamples =
                                FatigueScenarios
                                    .hrBackfill()
                                    .run.tracking.heartRateSamples,
                        ),
                ),
            )
            val notifications =
                object : HeartRateBackfillNotifications {
                    private val queue = Channel<RunId>(Channel.BUFFERED)
                    override val events = queue.receiveAsFlow()

                    override suspend fun notifyStored(runId: RunId) = queue.send(runId)
                }
            val listener = HeartRateBackfillListener(notifications, runs, contexts, backgroundScope)
            listener.install()
            listener.install()
            repeat(2) { notifications.notifyStored(noHr.id) }
            val after = runs.observe(noHr.id).first()!!
            assertEquals(true, after.tracking.fatigueEvaluation!!.driftDetected)
            assertEquals(10.0, after.tracking.fatigueEvaluation!!.decouplingPct!!, 0.1)
            assertEquals(
                before.tracking.fatigueEvaluation,
                after.tracking.fatigueEvaluation!!.copy(
                    hrLimitBpm = null,
                    hrLimitSource = null,
                    decouplingPct = null,
                    driftDetected = null,
                    overloadTotalMs = null,
                ),
            )
            assertEquals(
                before.tracking.copy(
                    heartRateSamples = after.tracking.heartRateSamples,
                    fatigueEvaluation = after.tracking.fatigueEvaluation,
                ),
                after.tracking,
            )
            assertEquals(before.report, after.report)
            assertEquals(before.judgement, after.judgement)
        }

    @Test
    fun `계산 중 새 심박 저장이 끼면 다시 읽어 최신 값으로 계산한다`() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8008)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.hrDrift()
            runs.restore(scenario.run)
            val contexts = FatigueContextLoader(runs, profiles)
            FatigueFinalizerImpl(runs, RunBackedFatigueEvaluationRepository(runs), contexts, clock).finish(scenario.run.id)
            var writes = 0
            val racing =
                object : RunRepository by runs {
                    override suspend fun updateFatigueHeartRate(
                        id: RunId,
                        expectedSamples: List<HeartRateSample>,
                        evaluation: FatigueEvaluation,
                    ): DomainResult<Unit> {
                        if (writes++ == 0) {
                            val old = runs.observe(id).first()!!
                            runs.restore(
                                old.copy(tracking = old.tracking.copy(heartRateSamples = expectedSamples.map { it.copy(bpm = 140) })),
                            )
                        }
                        return runs.updateFatigueHeartRate(id, expectedSamples, evaluation)
                    }
                }
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = kotlinx.coroutines.flow.emptyFlow<RunId>()

                    override suspend fun notifyStored(runId: RunId) = Unit
                }
            val listener = HeartRateBackfillListener(notifications, racing, contexts, backgroundScope)
            assertEquals(Unit, listener.recompute(scenario.run.id).getOrNull())
            assertEquals(2, writes)
            assertEquals(
                false,
                runs
                    .observe(scenario.run.id)
                    .first()!!
                    .tracking.fatigueEvaluation!!
                    .driftDetected,
            )
        }
}
