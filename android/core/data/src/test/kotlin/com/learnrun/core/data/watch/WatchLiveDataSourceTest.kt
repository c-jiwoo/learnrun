package com.learnrun.core.data.watch

import app.cash.turbine.test
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class WatchLiveDataSourceTest {
    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000214"))
    private val otherRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000314"))
    private val second = 1_000_000_000L
    private val clock = WatchClockSync(offsetNanos = 3 * second, roundTripNanos = 0)

    private val inbox = FakeInbox()
    private val source = WatchLiveDataSource(inbox)

    private fun packet(
        seq: Long,
        heartRate: Int = 140,
        run: Id = runId,
    ) = WatchLivePacket(
        run,
        seq,
        watchElapsedRealtimeNanos = (100 + seq) * second,
        cadenceSpm = 170.0,
        heartRateBpm = heartRate,
        trusted = true,
    )

    @Test
    fun `phone 시각으로 보정한 샘플만 낸다`() =
        runTest {
            source.open(runId, clock)

            source.samples(runId).test {
                inbox.send(packet(1))
                inbox.send(WatchCommandAck(runId, 1, WatchCommandResult.APPLIED))

                assertEquals(WatchLiveSample(98 * second, 170.0, 140, trusted = true), awaitItem())
                expectNoEvents()
            }
        }

    @Test
    fun `같은 seq와 다른 run의 packet은 내지 않는다`() =
        runTest {
            source.open(runId, clock)

            source.samples(runId).test {
                inbox.send(packet(1))
                inbox.send(packet(1))
                inbox.send(packet(1, run = otherRun))
                inbox.send(packet(2))

                assertEquals(98 * second, awaitItem().elapsedRealtimeNanos)
                assertEquals(99 * second, awaitItem().elapsedRealtimeNanos)
                expectNoEvents()
            }
        }

    @Test
    fun `처음 반영한 packet만 지연 측정 기록에 seq와 보정 시각을 남긴다`() =
        runTest {
            val trace = RecordingTrace()
            val traced = WatchLiveDataSource(inbox, trace)
            traced.open(runId, clock)

            traced.samples(runId).test {
                inbox.send(packet(1))
                inbox.send(packet(1))
                inbox.send(packet(2))
                awaitItem()
                awaitItem()
            }

            assertEquals(listOf("open $runId ${3 * second}", "recv $runId 1 ${98 * second}", "recv $runId 2 ${99 * second}"), trace.lines)
        }

    @Test
    fun `비정상 심박은 신뢰 못 함으로 낸다`() =
        runTest {
            source.open(runId, clock)

            source.samples(runId).test {
                inbox.send(packet(1, heartRate = 250))

                assertEquals(false, awaitItem().trusted)
            }
        }

    @Test
    fun `PHONE으로 전환해 닫으면 Flow가 끝나고 늦은 샘플은 버린다`() =
        runTest {
            source.open(runId, clock)

            source.samples(runId).test {
                inbox.send(packet(1))
                awaitItem()

                source.close(runId)
                awaitComplete()
            }
            inbox.send(packet(2))
            source.samples(runId).test { awaitComplete() }
        }

    @Test
    fun `측정을 열기 전에 구독해도 연 뒤의 샘플을 받는다`() =
        runTest {
            source.samples(runId).test {
                inbox.send(packet(1))
                expectNoEvents()

                source.open(runId, clock)
                inbox.send(packet(2))

                assertEquals(99 * second, awaitItem().elapsedRealtimeNanos)
            }
        }

    @Test
    fun `워치 측정을 열지 않은 run은 아무것도 내지 않는다`() =
        runTest {
            source.samples(otherRun).test {
                inbox.send(packet(1, run = otherRun))
                expectNoEvents()
            }
        }

    @Test
    fun `연결이 끊겨 메시지 Flow가 실패해도 006 Flow를 실패로 끝내지 않는다`() =
        runTest {
            val broken =
                WatchLiveDataSource(
                    object : WatchMessageInbox {
                        override fun messages(): Flow<WatchMessage> = flow { throw IllegalStateException("disconnected") }
                    },
                )
            broken.open(runId, clock)

            broken.samples(runId).test {
                expectNoEvents()
                broken.close(runId)
                awaitComplete()
            }
        }

    private class RecordingTrace : WatchLatencyTrace {
        val lines = mutableListOf<String>()

        override fun opened(
            runId: RunId,
            clock: WatchClockSync,
        ) {
            lines += "open $runId ${clock.offsetNanos}"
        }

        override fun received(
            runId: RunId,
            seq: Long,
            phoneSampleNanos: Long,
        ) {
            lines += "recv $runId $seq $phoneSampleNanos"
        }
    }

    private class FakeInbox : WatchMessageInbox {
        private val messages = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 16)

        fun send(message: WatchMessage) {
            messages.tryEmit(message)
        }

        override fun messages(): Flow<WatchMessage> = messages
    }
}
