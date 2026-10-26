package com.learnrun.feature.fatigue

import app.cash.turbine.test
import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FatigueSessionTest {
    @Test
    fun `과강도 뒤 같은 신호가 5분을 넘으면 멈춤 안내를 한 번 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.highHeartRate())
            harness.start()
            harness.run()
            val keys = harness.voice.requests.map { it.second.phraseKey }
            assertTrue(FatiguePhrases.OVERLOAD in keys)
            assertEquals(1, keys.count { it == FatiguePhrases.STOP })
            assertEquals(
                1.0,
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
                    .evidence["stopAdvice"],
            )
            assertTrue(harness.metronome.calls.isEmpty())
        }

    @Test
    fun `신호 저장 직전에 006이 진행 수치를 저장해도 최신 값을 유지한다`() =
        runTest(UnconfinedTestDispatcher()) {
            var checkpoints = 0
            val latest =
                TrackingPatch(
                    elapsedMs = 610_000,
                    movingMs = 605_000,
                    maxContinuousMovingMs = 605_000,
                    durationGoalAchieved = true,
                    distanceMeters = 1_600.0,
                    averagePaceSecPerKm = 378.0,
                    stepCount = 1_700,
                )
            val harness =
                SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min()) { repository ->
                    object : RunRepository by repository {
                        private suspend fun checkpoint(id: RunId) {
                            checkpoints++
                            repository.appendTracking(id, latest)
                        }

                        override suspend fun appendTracking(
                            id: RunId,
                            patch: TrackingPatch,
                        ) = checkpoint(id).let { repository.appendTracking(id, patch) }

                        override suspend fun appendFatigueSignals(
                            id: RunId,
                            signals: List<FatigueSignal>,
                        ) = checkpoint(id).let { repository.appendFatigueSignals(id, signals) }
                    }
                }
            harness.start()
            harness.runs.appendTracking(
                harness.scenario.run.id,
                latest.copy(elapsedMs = 600_000, movingMs = 600_000, distanceMeters = 1_500.0, stepCount = 1_600),
            )
            harness.run()

            val tracking = harness.stored().tracking
            assertTrue(checkpoints >= 3) // 신호 열림·발화·닫힘 저장 모두 006 저장과 교차한다.
            assertEquals(latest.elapsedMs, tracking.elapsedMs)
            assertEquals(latest.movingMs, tracking.movingMs)
            assertEquals(latest.maxContinuousMovingMs, tracking.maxContinuousMovingMs)
            assertEquals(latest.durationGoalAchieved, tracking.durationGoalAchieved)
            assertEquals(latest.distanceMeters, tracking.distanceMeters)
            assertEquals(latest.averagePaceSecPerKm, tracking.averagePaceSecPerKm)
            assertEquals(latest.stepCount, tracking.stepCount)
            assertTrue(tracking.fatigueSignals.single().spoken)
            assertTrue(tracking.fatigueSignals.single().endedAt != null)
        }

    @Test
    fun `신호가 열리고 닫힐 때 이벤트를 한 번씩 내고 observe와 저장 기록에 남긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start()

            harness.feed.events.test {
                harness.run()
                val opened = awaitItem()
                val closed = awaitItem()
                assertNull(opened.endedAt)
                assertEquals(opened.id, closed.id)
                assertTrue(closed.endedAt != null)
                cancelAndIgnoreRemainingEvents()
            }

            val snapshot = harness.feed.observe(harness.scenario.run.id).value
            assertTrue(snapshot.hasFatigueOrOverload)
            val stored =
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
            assertEquals(snapshot.signals.single(), stored)
            assertTrue(stored.endedAt != null)
        }

    @Test
    fun `케이던스 하락이면 메트로놈을 먼저 요청하고 FATIGUE 출처로 박자 문구를 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start()
            harness.run()

            val (_, request) = harness.voice.requests.first()
            val signal =
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
            assertEquals(FatiguePhrases.CADENCE, request.phraseKey)
            assertEquals(GuidanceSource.FATIGUE, request.source)
            assertEquals(signal.id, request.triggerSignalId)
            assertTrue(request.metronomeRequested)
            assertEquals(10_000L, request.expiresAfterMs)
            assertEquals("fatigue:${FatiguePhrases.CADENCE}", request.dedupeKey)
            assertEquals(MetronomeSource.FATIGUE to signal.id, harness.metronome.calls.first())
            assertTrue(signal.spoken)
        }

    @Test
    fun `메트로놈을 사용자가 꺼서 제안만 해도 같은 문구를 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.metronome.userTurnedOff = true
            harness.start()
            harness.run()

            assertEquals(
                FatiguePhrases.CADENCE,
                harness.voice.requests
                    .first()
                    .second.phraseKey,
            )
        }

    @Test
    fun `재생 지연이 만료를 넘으면 발화로 세지 않고 다음 tick에 다시 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.voice.delayMs = { 12_000L }
            harness.start()
            harness.run()

            assertTrue(harness.voice.requests.size >= 2)
            assertTrue(harness.voice.outcomes.all { it is GuidanceResult.Skipped && it.reason == SkipReason.EXPIRED })
            assertFalse(
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .single()
                    .spoken,
            )
        }

    @Test
    fun `음성을 껐으면 같은 신호로 다시 요청하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.voice.voiceDisabled = true
            harness.start()
            harness.run()

            assertEquals(1, harness.voice.requests.size)
            assertEquals(
                1,
                harness
                    .stored()
                    .tracking.fatigueSignals.size,
            )
        }

    @Test
    fun `Finished 뒤에는 판정하지 않고 판정 요약도 쓰지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start()
            // 저하가 시작되기 전(이동 10분)까지만 흘리고 끝낸다.
            harness.run(count = 600)
            harness.finish()
            harness.samples.drop(600).forEach { harness.reader.emit(it) }

            assertTrue(harness.voice.requests.isEmpty())
            assertTrue(
                harness
                    .stored()
                    .tracking.fatigueSignals
                    .isEmpty(),
            )
            assertNull(harness.stored().tracking.fatigueEvaluation)
        }

    @Test
    fun `워치만 달리기는 세션을 만들지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.start(mode = RunMode.WATCH)
            harness.run()

            assertTrue(harness.voice.requests.isEmpty())
            assertTrue(harness.events.isEmpty())
        }
}
