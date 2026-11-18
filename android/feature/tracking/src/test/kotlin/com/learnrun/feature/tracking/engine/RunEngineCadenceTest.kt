package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

// T051: 엔진 케이던스·심박 기록(FR-012~014).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineCadenceTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    @Test
    fun `직접 들어온 0 이하 심박은 checkpoint와 종료를 막지 않고 양수 이상치는 남긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment().copy(mode = RunMode.PHONE_WATCH, phonePosition = null), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 12) { second ->
                val bpm =
                    when (second.toInt()) {
                        1 -> 0
                        2 -> -1
                        3 -> 1
                        4 -> 29
                        5 -> 231
                        else -> 150
                    }
                h.engine.onWatch(WatchLiveSample(second * EngineHarness.SECOND, 176.0, bpm))
            }

            assertEquals(DomainResult.Success(Unit), h.engine.finish(FinishReason.USER))
            val tracking = h.store.finished.single()
            assertEquals(DomainResult.Success(tracking), tracking.validate())
            assertEquals(listOf(1, 29, 231), tracking.heartRateSamples!!.take(3).map { it.bpm })
            assertTrue(tracking.heartRateSamples!!.take(3).all { !it.trusted })
            assertTrue(tracking.heartRateSamples!!.all { it.bpm > 0 })
            assertTrue(
                h.store.checkpoints
                    .flatMap { it.second?.heartRateSamples.orEmpty() }
                    .all { it.bpm > 0 },
            )
            assertTrue(tracking.cadenceSamples.isNotEmpty())
        }

    @Test
    fun `휴대폰만이면 걸음 센서로 5초마다 케이던스를 남기고 걸음 수를 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 300)
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertTrue(tracking.cadenceSamples.all { it.source == CadenceSource.PHONE })
            assertEquals(59, tracking.cadenceSamples.size)
            assertEquals(170.0, tracking.cadenceSamples.last().spm, 1.0)
            assertEquals(true, tracking.cadenceValid)
            assertEquals(850.0, tracking.stepCount!!.toDouble(), 3.0)
            assertNull(tracking.heartRateSamples)
        }

    @Test
    fun `휴대폰+워치는 워치 케이던스만 남기고 워치가 3분 끊긴 구간은 비우며 걸음 수는 휴대폰 센서로 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(mode = RunMode.PHONE_WATCH), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 400) { second ->
                // 120~299초 3분 동안 워치 값이 오지 않는다.
                if (second !in 120..299) h.engine.onWatch(WatchLiveSample(second * EngineHarness.SECOND, 176.0, 150))
            }
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertTrue(tracking.cadenceSamples.all { it.source == CadenceSource.WATCH && it.spm == 176.0 })
            val gap =
                tracking.cadenceSamples.zipWithNext().maxOf { (a, b) -> Duration.between(a.at, b.at) }
            assertTrue(gap >= Duration.ofMinutes(3), "가장 긴 빈 구간 $gap")
            assertTrue(tracking.heartRateSamples!!.all { it.source == HeartRateSource.WATCH_LIVE && it.bpm == 150 })
            // 워치는 걸음 수를 보내지 않아 휴대폰 걸음 센서로 센다(006 FR-012, T221). 400초 × 170spm
            assertEquals(1133.0, tracking.stepCount!!.toDouble(), 3.0)
        }

    @Test
    fun `휴대폰+워치 이어 달리기는 저장한 걸음 기준점으로 처음부터 센다`() =
        runTest(UnconfinedTestDispatcher()) {
            val start = TrackingStarts.maintenance25Min(mode = RunMode.PHONE_WATCH)
            val h = EngineHarness(start, backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 120) { second -> h.engine.onWatch(WatchLiveSample(second * EngineHarness.SECOND, 176.0, 150)) }
            val session = h.store.row!!
            assertTrue(session.stepCounterBase != null)

            val resumed = EngineHarness(start, backgroundScope, session = session, clock = h.clock, store = h.store)
            resumed.engine.resumeAfterGap(5_000)
            resumed.replay(track, fromSecond = 121, toSecond = 240) { second ->
                resumed.engine.onWatch(WatchLiveSample(second * EngineHarness.SECOND, 176.0, 150))
            }
            resumed.engine.finish(FinishReason.USER)

            // 240초 × 170spm. 기준점을 새로 잡았다면 120초 뒤 걸음만 남는다.
            assertEquals(
                680.0,
                h.store.finished
                    .single()
                    .stepCount!!
                    .toDouble(),
                3.0,
            )
        }

    @Test
    fun `휴대폰+워치인데 휴대폰 걸음 센서·권한이 없으면 걸음 수를 비운다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h =
                EngineHarness(
                    TrackingStarts.maintenance25Min(mode = RunMode.PHONE_WATCH),
                    backgroundScope,
                    phoneCadenceAvailable = false,
                )
            h.engine.begin()
            h.replay(track, toSecond = 60) { second -> h.engine.onWatch(WatchLiveSample(second * EngineHarness.SECOND, 176.0, 150)) }
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            assertTrue(tracking.cadenceSamples.all { it.source == CadenceSource.WATCH })
            assertNull(tracking.stepCount)
        }

    @Test
    fun `분리된 워치 이벤트에서 tick마다 최신 심박을 저장하고 종료 직전 심박도 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(mode = RunMode.PHONE_WATCH), backgroundScope)
            h.engine.begin()
            h.replay(track, toSecond = 20) { second ->
                val now = second * EngineHarness.SECOND
                h.engine.onWatch(WatchLiveSample(now - EngineHarness.SECOND / 2, null, 150))
                h.engine.onWatch(WatchLiveSample(now, null, 152, trusted = false))
                h.engine.onWatch(WatchLiveSample(now, 176.0, null))
            }
            h.clock.advanceMs(500)
            h.engine.onWatch(WatchLiveSample(h.clock.elapsedRealtimeNanos(), null, 154))
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            val heartRates = tracking.heartRateSamples!!
            assertEquals(21, heartRates.size)
            assertTrue(heartRates.dropLast(1).all { it.bpm == 152 && !it.trusted })
            assertEquals(TrackReplaySource.DEFAULT_START.plusMillis(1_000), heartRates.first().at)
            assertEquals(TrackReplaySource.DEFAULT_START.plusMillis(20_500), heartRates.last().at)
            assertEquals(154, heartRates.last().bpm)
            assertTrue(tracking.cadenceSamples.isNotEmpty())
            assertTrue(tracking.cadenceSamples.all { it.source == CadenceSource.WATCH && it.spm == 176.0 })
        }

    @Test
    fun `휴대폰만인데 센서·권한이 없으면 한 번 알리고 케이던스 없이 기록하며 이어 달려도 다시 알리지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, phoneCadenceAvailable = false)
            h.engine.begin()
            h.replay(track, toSecond = 60)

            assertEquals(listOf(TrackingPhrases.CADENCE_UNAVAILABLE), h.voice.requests.map { it.phraseKey })
            // 첫 snapshot 전에 요청하면 실제 큐가 NO_SESSION으로 버려 한 번도 들리지 않는다(T081 에뮬레이터에서 발견).
            assertEquals(emptyList<String>(), h.voice.withoutSession.map { it.phraseKey })
            assertEquals(
                true,
                h.holder.snapshot.value!!
                    .cadenceUnavailable,
            )
            val session = h.store.row!!
            assertEquals(true, session.warnings.noCadence)

            val resumed =
                EngineHarness(
                    TrackingStarts.maintenance25Min(),
                    backgroundScope,
                    session = session,
                    clock = h.clock,
                    store = h.store,
                    phoneCadenceAvailable = false,
                )
            resumed.engine.resumeAfterGap(5_000)
            resumed.engine.finish(FinishReason.USER)

            assertEquals(emptyList<String>(), resumed.voice.requests.map { it.phraseKey })
            val tracking = h.store.finished.single()
            assertEquals(emptyList<Any>(), tracking.cadenceSamples)
            assertNull(tracking.stepCount)
            assertNull(tracking.cadenceValid)
        }
}
