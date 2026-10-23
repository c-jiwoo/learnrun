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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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
                    fatigueSignals = after.tracking.fatigueSignals,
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
            val initial = runs.observe(scenario.run.id).first()!!
            runs.restore(
                initial.copy(
                    tracking =
                        initial.tracking.copy(
                            fatigueEvaluation = initial.tracking.fatigueEvaluation!!.copy(decouplingPct = null),
                        ),
                ),
            )
            var writes = 0
            val racing =
                object : RunRepository by runs {
                    override suspend fun updateFatigueHeartRate(
                        id: RunId,
                        expectedSamples: List<HeartRateSample>,
                        evaluation: FatigueEvaluation,
                        driftSignals: List<com.learnrun.core.domain.model.run.FatigueSignal>?,
                    ): DomainResult<Unit> {
                        if (writes++ == 0) {
                            val old = runs.observe(id).first()!!
                            runs.restore(
                                old.copy(tracking = old.tracking.copy(heartRateSamples = expectedSamples.map { it.copy(bpm = 140) })),
                            )
                        }
                        return runs.updateFatigueHeartRate(id, expectedSamples, evaluation, driftSignals)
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

    @Test
    fun startupRecoversWithoutNotificationAndLaterChangesFollowNotifications() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8090)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.hrDrift()
            val contexts = FatigueContextLoader(runs, profiles)
            runs.restore(scenario.run.copy(tracking = scenario.run.tracking.copy(heartRateSamples = null)))
            FatigueFinalizerImpl(runs, RunBackedFatigueEvaluationRepository(runs), contexts, clock).finish(scenario.run.id)
            val before = runs.observe(scenario.run.id).first()!!
            // 보충 저장 직후 프로세스가 죽어 알림이 없었다.
            runs.restore(before.copy(tracking = before.tracking.copy(heartRateSamples = scenario.run.tracking.heartRateSamples)))
            val events = kotlinx.coroutines.flow.MutableSharedFlow<RunId>(extraBufferCapacity = 8)
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = events

                    override suspend fun notifyStored(runId: RunId) = events.emit(runId)
                }
            HeartRateBackfillListener(notifications, runs, contexts, backgroundScope).install()
            runCurrent()
            val restored = runs.observe(scenario.run.id).first()!!
            assertEquals(true, restored.tracking.fatigueEvaluation!!.driftDetected)
            assertEquals(
                1,
                restored.tracking.fatigueSignals.count { it.kind == com.learnrun.core.domain.model.run.FatigueSignalKind.DRIFT },
            )
            runs.restore(
                restored.copy(
                    tracking =
                        restored.tracking.copy(
                            heartRateSamples = restored.tracking.heartRateSamples!!.map { it.copy(bpm = 140) },
                        ),
                ),
            )
            // 평소에는 기록 전체를 주기적으로 다시 계산하지 않는다.
            advanceTimeBy(5 * 60_000L)
            runCurrent()
            assertEquals(
                true,
                runs
                    .observe(scenario.run.id)
                    .first()!!
                    .tracking.fatigueEvaluation!!
                    .driftDetected,
            )

            notifications.notifyStored(scenario.run.id)
            runCurrent()
            val updated = runs.observe(scenario.run.id).first()!!
            assertEquals(false, updated.tracking.fatigueEvaluation!!.driftDetected)
            assertEquals(before.tracking.fatigueSignals, updated.tracking.fatigueSignals)
            assertEquals(before.tracking.voiceLogs, updated.tracking.voiceLogs)
        }

    @Test
    fun storedRunsAreScannedOnlyAtStartup() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8093)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.hrDrift()
            val contexts = FatigueContextLoader(runs, profiles)
            runs.restore(scenario.run)
            FatigueFinalizerImpl(runs, RunBackedFatigueEvaluationRepository(runs), contexts, clock).finish(scenario.run.id)
            var visits = 0
            val counting =
                object : RunRepository by runs {
                    override fun observe(id: RunId): kotlinx.coroutines.flow.Flow<com.learnrun.core.domain.model.run.RunRecord?> {
                        visits += 1
                        return runs.observe(id)
                    }
                }
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = kotlinx.coroutines.flow.emptyFlow<RunId>()

                    override suspend fun notifyStored(runId: RunId) = Unit
                }
            HeartRateBackfillListener(notifications, counting, contexts, backgroundScope).install()
            runCurrent()
            val atStartup = visits
            assertTrue(atStartup > 0)

            advanceTimeBy(10 * 60_000L)
            runCurrent()

            assertEquals(atStartup, visits)
        }

    @Test
    fun exhaustedConflictsAreRetriedWithoutAnotherNotification() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8091)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.hrDrift()
            val contexts = FatigueContextLoader(runs, profiles)
            runs.restore(scenario.run.copy(tracking = scenario.run.tracking.copy(heartRateSamples = null)))
            FatigueFinalizerImpl(runs, RunBackedFatigueEvaluationRepository(runs), contexts, clock).finish(scenario.run.id)
            val before = runs.observe(scenario.run.id).first()!!
            runs.restore(before.copy(tracking = before.tracking.copy(heartRateSamples = scenario.run.tracking.heartRateSamples)))
            var writes = 0
            val racing =
                object : RunRepository by runs {
                    override suspend fun updateFatigueHeartRate(
                        id: RunId,
                        expectedSamples: List<HeartRateSample>,
                        evaluation: FatigueEvaluation,
                        driftSignals: List<com.learnrun.core.domain.model.run.FatigueSignal>?,
                    ): DomainResult<Unit> {
                        if (++writes <= 3) {
                            return DomainResult.Failure(
                                com.learnrun.core.domain.common.DomainError
                                    .Conflict("HR_SAMPLES_CHANGED"),
                            )
                        }
                        return runs.updateFatigueHeartRate(id, expectedSamples, evaluation, driftSignals)
                    }
                }
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = kotlinx.coroutines.flow.emptyFlow<RunId>()

                    override suspend fun notifyStored(runId: RunId) = Unit
                }
            HeartRateBackfillListener(notifications, racing, contexts, backgroundScope).install()
            runCurrent()
            assertEquals(3, writes)
            assertNull(
                runs
                    .observe(scenario.run.id)
                    .first()!!
                    .tracking.fatigueEvaluation!!
                    .driftDetected,
            )
            advanceTimeBy(30_001)
            runCurrent()
            assertEquals(4, writes)
            assertEquals(
                true,
                runs
                    .observe(scenario.run.id)
                    .first()!!
                    .tracking.fatigueEvaluation!!
                    .driftDetected,
            )
            advanceTimeBy(30_001)
            runCurrent()
            assertEquals(4, writes)
        }

    @Test
    fun startupVisitsAllPagesEvenWhenStartTimesAreIdentical() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8092)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.build("RECOVERY_PAGING") { phase(1.0, 360.0, 172.0) }
            val evaluation =
                com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
                    .calculate(
                        scenario.run,
                        emptyList(),
                        scenario.context(),
                        clock.now(),
                    ).evaluation
            val base = scenario.run.copy(tracking = scenario.run.tracking.copy(fatigueEvaluation = evaluation))
            // 시작 시각이 모두 같은 기록 51개. id만 다르고 start·체크인의 runId도 그 id로 맞춘다.
            repeat(51) { index ->
                val id =
                    com.learnrun.core.domain.model
                        .Id(java.util.UUID(0, index.toLong()))
                val restored = runs.restore(FatigueScenarios.earlierRun(base, id, hoursBefore = 0, perceivedExertion = null, passed = null))
                assertTrue(restored is com.learnrun.core.domain.common.DomainResult.Success)
            }
            val visited = mutableSetOf<RunId>()
            val observing =
                object : RunRepository by runs {
                    override fun observe(id: RunId): kotlinx.coroutines.flow.Flow<com.learnrun.core.domain.model.run.RunRecord?> {
                        visited += id
                        return runs.observe(id)
                    }
                }
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = kotlinx.coroutines.flow.emptyFlow<RunId>()

                    override suspend fun notifyStored(runId: RunId) = Unit
                }
            HeartRateBackfillListener(notifications, observing, FatigueContextLoader(runs, profiles), backgroundScope).install()
            runCurrent()
            assertEquals(51, visited.size)
        }

    @Test
    fun startupScanResumesFromCursorAfterPageReadFailure() =
        runTest {
            val clock = FatigueScenarios.clock()
            val ids = SeededIdGenerator(8094)
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, ids)
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, ids)
            val scenario = FatigueScenarios.build("RECOVERY_PAGE_FAILURE") { phase(1.0, 360.0, 172.0) }
            val evaluation =
                com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
                    .calculate(scenario.run, emptyList(), scenario.context(), clock.now())
                    .evaluation
            val base = scenario.run.copy(tracking = scenario.run.tracking.copy(fatigueEvaluation = evaluation))
            repeat(51) { index ->
                val id =
                    com.learnrun.core.domain.model
                        .Id(java.util.UUID(0, index.toLong()))
                runs.restore(FatigueScenarios.earlierRun(base, id, hoursBefore = 0, perceivedExertion = null, passed = null))
            }
            val visited = mutableSetOf<RunId>()
            var pageReads = 0
            val flaky =
                object : RunRepository by runs {
                    override fun observe(id: RunId): kotlinx.coroutines.flow.Flow<com.learnrun.core.domain.model.run.RunRecord?> {
                        visited += id
                        return runs.observe(id)
                    }

                    // 두 번째 페이지 읽기만 한 번 실패한다(앱 시작 직후 DB 일시 오류).
                    override fun observePage(
                        query: com.learnrun.core.domain.port.RunQuery,
                    ): kotlinx.coroutines.flow.Flow<List<com.learnrun.core.domain.model.run.RunRecord>> {
                        if (++pageReads == 2) throw IllegalStateException("db busy")
                        return runs.observePage(query)
                    }
                }
            val notifications =
                object : HeartRateBackfillNotifications {
                    override val events = kotlinx.coroutines.flow.emptyFlow<RunId>()

                    override suspend fun notifyStored(runId: RunId) = Unit
                }
            HeartRateBackfillListener(notifications, flaky, FatigueContextLoader(runs, profiles), backgroundScope).install()
            runCurrent()
            assertEquals(50, visited.size)

            // 30초 뒤 실패한 두 번째 페이지부터 이어 읽는다. 첫 페이지는 다시 읽지 않는다.
            advanceTimeBy(30_001)
            runCurrent()

            assertEquals(51, visited.size)
            assertEquals(3, pageReads)
        }
}
