package com.learnrun.app.watch

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T044 phone 쪽 protocol 계약.
 *
 * - protocol version이 맞지 않는 packet은 무시한다(contracts/watch-live.md).
 * - 같은 seq의 packet은 한 번만 반영한다(재전송 멱등성).
 */
@RunWith(AndroidJUnit4::class)
class WatchProtocolContractTest {
    private val scope = CoroutineScope(Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun livePacketsIgnoreIncompatibleVersionAndDuplicateSeq() =
        runBlocking {
            val packets = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 16)
            val source =
                WatchLiveDataSource(
                    object : WatchMessageInbox {
                        override fun messages(): Flow<WatchMessage> = packets
                    },
                )
            val received = mutableListOf<WatchLiveSample>()
            val collecting = scope.launch { source.samples(WatchScenarios.RUN_ID).collect { received += it } }
            source.open(WatchScenarios.RUN_ID, WatchClockSync(offsetNanos = 0, roundTripNanos = 0))
            delay(200)

            val base = WatchScenarios.livePackets(WatchScenarios.RUN_ID, count = 3)
            packets.emit(base[0].copy(protocolVersion = "2.0"))
            packets.emit(base[1])
            packets.emit(base[1])
            packets.emit(base[2])
            packets.emit(WatchLivePacket(WatchScenarios.OTHER_RUN_ID, 9, 9_000_000_000L, 170.0, 150, true))
            waitUntil { received.size >= 2 }
            delay(200)
            source.close(WatchScenarios.RUN_ID)
            collecting.cancel()

            assertEquals(
                listOf(base[1].watchElapsedRealtimeNanos, base[2].watchElapsedRealtimeNanos),
                received.map { it.elapsedRealtimeNanos },
            )
        }

    private suspend fun waitUntil(condition: () -> Boolean) =
        withTimeout(5_000) {
            while (!condition()) delay(10)
        }
}
