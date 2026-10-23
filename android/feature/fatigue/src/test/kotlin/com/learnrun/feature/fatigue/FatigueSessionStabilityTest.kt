package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FatigueSessionStabilityTest {
    @Test
    fun `신호 전달이 막힌 중에도 SamplesDropped 뒤 Finished를 처리한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start()
            runCurrent()
            harness.run(count = 1_050)
            val signal =
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
            val state = harness.feed.observe(harness.scenario.run.id)
            val gate = CompletableDeferred<Unit>()
            backgroundScope.launch { harness.feed.events.collect { gate.await() } }
            runCurrent()
            val filler = backgroundScope.launch { repeat(40) { harness.feed.publish(harness.scenario.run.id, signal) } }
            runCurrent()
            val samples = backgroundScope.launch { harness.run() }
            runCurrent()
            harness.reader.emit(RunEvent.SamplesDropped(1))
            harness.finish()
            runCurrent()
            assertTrue(state.value.closed)
            filler.cancel()
            samples.cancel()
            gate.complete(Unit)
        }

    @Test
    fun `복원 읽기 중 Finished를 받으면 초기화를 취소하고 뒤늦게 세션을 만들지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val harness =
                SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min()) { repository ->
                    object : RunRepository by repository {
                        override fun observe(id: RunId) =
                            flow {
                                gate.await()
                                emitAll(repository.observe(id))
                            }
                    }
                }
            harness.start()
            harness.finish()
            gate.complete(Unit)
            runCurrent()
            harness.run()
            assertTrue(harness.voice.requests.isEmpty())
            assertTrue(harness.events.isEmpty())
        }

    @Test
    fun `초기화 중 Started가 다시 오면 이전 초기화는 취소하고 한 세션만 구독한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            var reads = 0
            val harness =
                SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min()) { repository ->
                    object : RunRepository by repository {
                        override fun observe(id: RunId) =
                            flow {
                                reads++
                                gate.await()
                                emitAll(repository.observe(id))
                            }
                    }
                }
            harness.start()
            harness.reader.emit(RunEvent.Started(harness.scenario.run.id))
            gate.complete(Unit)
            runCurrent()
            harness.run()
            assertTrue(reads >= 2)
            assertEquals(1, harness.events.count { it.second.endedAt == null })
            assertEquals(
                1,
                harness
                    .stored()
                    .tracking.fatigueSignals.size,
            )
        }

    @Test
    fun `snapshot이 null인 워치 기록은 휴대폰 세션으로 시작하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start(
                mode = RunMode.WATCH,
                stored =
                    harness.scenario.run.copy(
                        mode = RunMode.WATCH,
                        tracking = Tracking.empty(),
                        report = null,
                        supplementedGroups = emptySet(),
                    ),
            )
            harness.reader.finish(harness.scenario.run.id)
            harness.reader.emit(RunEvent.Started(harness.scenario.run.id))
            runCurrent()
            harness.run()
            assertTrue(harness.voice.requests.isEmpty())
            assertTrue(harness.events.isEmpty())
        }

    @Test
    fun `snapshot보다 Started가 먼저 온 휴대폰 기록은 저장된 모드로 시작한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start()
            harness.reader.finish(harness.scenario.run.id)
            harness.reader.emit(RunEvent.Started(harness.scenario.run.id))
            runCurrent()
            harness.run()
            assertTrue(harness.voice.requests.isNotEmpty())
        }

    @Test
    fun `안내 결과가 없어도 timeout 뒤 다시 판정하고 뒤늦은 이전 결과는 무시한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val results = MutableSharedFlow<GuidanceResult>(extraBufferCapacity = 8)
            val harness =
                SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min(), wrapVoice = { original ->
                    object : VoiceGuidance by original {
                        override val results = results
                    }
                })
            harness.start()
            runCurrent()
            harness.run(count = 1_050)
            assertEquals(1, harness.voice.requests.size)
            val oldTicket =
                harness.voice.requests
                    .first()
                    .first
            advanceTimeBy(11_001)
            runCurrent()
            results.emit(GuidanceResult.Spoken(oldTicket, harness.now, "늦은 결과"))
            harness.samples.drop(1_050).take(10).forEach {
                harness.now = it.at
                harness.reader.emit(it)
            }
            assertEquals(2, harness.voice.requests.size)
            assertTrue(
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .none { it.spoken },
            )
        }

    @Test
    fun `voice request가 던져도 샘플 구독을 유지하고 재시도 간격 뒤 회복한다`() =
        runTest(UnconfinedTestDispatcher()) {
            var attempts = 0
            val harness =
                SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min(), wrapVoice = { original ->
                    object : VoiceGuidance by original {
                        override fun request(req: GuidanceRequest) = if (++attempts == 1) error("TTS 요청 실패") else original.request(req)
                    }
                })
            harness.start()
            runCurrent()
            harness.run()
            assertTrue(attempts >= 2)
            assertTrue(
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
                    .spoken,
            )
        }

    @Test
    fun `SamplesDropped가 있는 창은 피로 지속 판정에 넣지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start()
            runCurrent()
            harness.samples.forEach {
                harness.reader.emit(RunEvent.SamplesDropped(1))
                harness.now = it.at
                harness.reader.emit(it)
            }
            assertTrue(harness.events.isEmpty())
            assertTrue(harness.voice.requests.isEmpty())
        }

    @Test
    fun `신호 저장 실패는 다음 프레임에서 재시도해 발화와 닫힘을 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            var attempts = 0
            val harness =
                SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min()) { repository ->
                    object : RunRepository by repository {
                        override suspend fun appendFatigueSignals(
                            id: RunId,
                            signals: List<FatigueSignal>,
                        ): DomainResult<Unit> =
                            if (++attempts == 1) DomainResult.Failure(DomainError.Offline) else repository.appendFatigueSignals(id, signals)
                    }
                }
            harness.start()
            runCurrent()
            harness.run()
            assertTrue(attempts >= 3)
            val signal =
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
            assertTrue(signal.spoken)
            assertTrue(signal.endedAt != null)
        }

    @Test
    fun `열린 신호가 있는 중간 기록을 복원하면 id를 유지하고 이미 말한 신호를 이중 발화하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val first = SessionHarness(backgroundScope, scenario)
            first.start()
            runCurrent()
            first.run(count = 1_050)
            val savedSignal =
                first
                    .stored()
                    .tracking.fatigueSignals
                    .single()
            assertTrue(savedSignal.endedAt == null)
            val cutoff = first.now
            val tracking =
                scenario.run.tracking.copy(
                    endedAt = null,
                    trackingEndReason = null,
                    elapsedMs = 1_050_000,
                    movingMs = 1_050_000,
                    routePoints =
                        scenario.run.tracking.routePoints
                            .filter { !it.at.isAfter(cutoff) },
                    cadenceSamples =
                        scenario.run.tracking.cadenceSamples
                            .filter { !it.at.isAfter(cutoff) },
                    fatigueSignals = listOf(savedSignal),
                    voiceLogs = emptyList(),
                )
            val harness = SessionHarness(backgroundScope, scenario)
            harness.start(stored = scenario.run.copy(tracking = tracking, report = null, supplementedGroups = emptySet()))
            runCurrent()
            harness.run()
            val restored =
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
            assertEquals(savedSignal.id, restored.id)
            assertTrue(restored.spoken)
            assertTrue(restored.endedAt != null)
            assertTrue(harness.voice.requests.isEmpty())
            val observed = first.feed.observe(scenario.run.id)
            val previousRequests = first.voice.requests.size
            first.runs.restore(scenario.run.copy(tracking = tracking, report = null, supplementedGroups = emptySet()))
            first.reader.emit(RunEvent.Started(scenario.run.id))
            runCurrent()
            first.run()
            assertEquals(
                savedSignal.id,
                first
                    .stored()
                    .tracking.fatigueSignals
                    .single()
                    .id,
            )
            assertEquals(previousRequests, first.voice.requests.size)
            assertTrue(!observed.value.closed)
            assertTrue(
                observed.value.signals
                    .single()
                    .endedAt != null,
            )
            harness.finish()
            assertEquals(0, harness.feed.retainedRunCount)
        }
}
