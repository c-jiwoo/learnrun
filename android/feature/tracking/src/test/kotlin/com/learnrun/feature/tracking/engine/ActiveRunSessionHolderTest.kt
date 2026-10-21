package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// T020: 1Hz 샘플 buffer 120을 넘기면 버린 개수를 SamplesDropped로 알린다.
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveRunSessionHolderTest {
    private fun sample(second: Int) =
        RunSample(
            at = TrackReplaySource.DEFAULT_START.plusSeconds(second.toLong()),
            elapsedMs = second * 1_000L,
            movingMs = second * 1_000L,
            distanceMeters = second * 2.5,
            speedMps = 2.5,
            paceSecPerKm = 400.0,
            liveGap = null,
            cadenceSpm = null,
            cadenceSource = null,
            heartRateBpm = null,
            altitudeMeters = null,
            excluded = false,
            excludedReason = null,
            policyTag = null,
            paceState = null,
        )

    @Test
    fun `느린 구독자가 buffer를 채우면 넘친 샘플 수를 알린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val holder = ActiveRunSessionHolder()
            val events = mutableListOf<RunEvent>()
            holder.events.onEach { events += it }.launchIn(backgroundScope)
            val gate = CompletableDeferred<Unit>()
            val received = mutableListOf<RunSample>()
            backgroundScope.launch {
                holder.samples.collect {
                    gate.await()
                    received += it
                }
            }

            // 구독자가 첫 샘플을 붙잡고 있는 동안 1 + 120개가 차고 나머지 5개는 버린다.
            repeat(126) { holder.emit(sample(it)) }
            gate.complete(Unit)
            runCurrent()
            holder.emit(sample(126))
            runCurrent()

            assertEquals(listOf(RunEvent.SamplesDropped(5)), events)
            assertEquals(122, received.size)
        }

    @Test
    fun `버린 샘플을 알리기 전에 달리기가 끝나도 버린 수를 알린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val holder = ActiveRunSessionHolder()
            val events = mutableListOf<RunEvent>()
            holder.events.onEach { events += it }.launchIn(backgroundScope)
            val gate = CompletableDeferred<Unit>()
            backgroundScope.launch { holder.samples.collect { gate.await() } }

            repeat(126) { holder.emit(sample(it)) }
            holder.clear()

            assertEquals(listOf(RunEvent.SamplesDropped(5)), events)
        }
}
