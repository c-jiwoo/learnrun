package com.learnrun.feature.tracking.engine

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
    fun `휴대폰+워치는 워치 값만 남기고 워치가 3분 끊긴 구간은 비운다`() =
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
            assertNull(tracking.stepCount)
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
