package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// runner의 1초 tick 대기가 실제 코루틴 시간이 아니라 주입한 RunWaiter를 거치는지 본다(015 T006).
// 시뮬레이터는 이 port로 배속·일시정지를 건다.
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineRunnerWaiterTest {
    private object NoLocations : LocationUpdates {
        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = emptyFlow()

        override fun availability(): Flow<LocationAvailability> = emptyFlow()
    }

    /** 대기 요청을 기록하고, 테스트가 허락할 때마다 가상 시계를 그만큼 움직인 뒤 돌려준다. */
    private class StepWaiter(
        private val clock: ReplayClock,
    ) : RunWaiter {
        val requested = mutableListOf<Long>()
        private val permits = Channel<Unit>(Channel.UNLIMITED)

        fun release(count: Int) = repeat(count) { permits.trySend(Unit) }

        override suspend fun delay(ms: Long) {
            requested += ms
            permits.receive()
            clock.advanceMs(ms)
        }

        override suspend fun <T> withTimeoutOrNull(
            ms: Long,
            block: suspend CoroutineScope.() -> T,
        ): T? = RunWaiter.REAL.withTimeoutOrNull(ms, block)
    }

    @Test
    fun `tick 대기는 주입한 waiter를 거치고 실제 시간을 흘리지 않아도 진행한다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val waiter = StepWaiter(h.clock)
            val runner =
                RunEngineRunner(
                    engine = h.engine,
                    locations = NoLocations,
                    fatigueSignals = emptyFlow(),
                    monotonic = h.clock,
                    dispatcher = StandardTestDispatcher(testScheduler),
                    waiter = waiter,
                )
            runner.onEngine { begin() }

            val job = runner.launch(backgroundScope)
            runCurrent()
            waiter.release(3)
            runCurrent()

            assertEquals(listOf(1_000L, 1_000L, 1_000L, 1_000L), waiter.requested)
            assertEquals(
                3_000L,
                h.holder.snapshot.value!!
                    .elapsedMs,
            )
            assertEquals(0L, testScheduler.currentTime)
            job.cancel()
        }
}
