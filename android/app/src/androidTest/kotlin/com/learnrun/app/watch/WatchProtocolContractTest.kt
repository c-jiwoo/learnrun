package com.learnrun.app.watch

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.PhoneWatchPrepSender
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.data.watch.WatchMessageOutbox
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.FakeWatchDataLayer
import com.learnrun.core.fixtures.watch.WatchPrep
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.ZoneId

/**
 * T044 phone 쪽 protocol 계약. 메시지를 [WatchMessageCodec] 바이트로 바꿨다 다시 읽어 실제 Data Layer와 같은 경로로 보낸다.
 *
 * - protocol version이 맞지 않는 ACK·packet은 무시한다(contracts/watch-prerun.md, watch-live.md).
 * - 같은 seq의 packet은 한 번만 반영한다(재전송 멱등성).
 * - 정상 005 handoff만 워치에 닿고, ID 누락·불일치·PHONE_WATCH·인터벌 준비는 보내지 않고 막는다.
 *
 * 워치 기록을 001에 같은 runId로 저장하는 계약은 US6(MR !177)가 dev에 들어온 뒤 `WatchRecordImporter`로 더한다.
 */
@RunWith(AndroidJUnit4::class)
class WatchProtocolContractTest {
    private val layer = FakeWatchDataLayer()
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val scope = CoroutineScope(Dispatchers.Default)

    // phone → watch: 바이트로 바꿔 보낸다. 깨진 형식이면 encode가 null이라 보내지 못한다.
    private val outbox =
        WatchMessageOutbox { message ->
            val bytes = WatchMessageCodec.encode(message) ?: return@WatchMessageOutbox DomainResult.Failure(DomainError.Offline)
            layer.sendToWatch(checkNotNull(WatchMessageCodec.decode(bytes)))
        }

    // watch → phone: 역시 바이트를 거친다.
    private val inbox =
        object : WatchMessageInbox {
            override fun messages(): Flow<WatchMessage> =
                layer.phoneMessages().map { checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(it)))) }
        }

    private val sender = PhoneWatchPrepSender(outbox, inbox, clock, timeout = Duration.ofMillis(500))

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun validHandoffReachesWatchWithSameRunIdAndSnapshot() =
        runBlocking {
            val prep = WatchScenarios.watchPrep()

            val result = sender.send(prep.request, prep.snapshot)

            assertEquals(DomainResult.Success(Unit), result)
            val envelope = layer.receivedByWatch.filterIsInstance<WatchPrepEnvelope>().single()
            assertEquals(WatchScenarios.RUN_ID, envelope.snapshot.runId)
            assertEquals(prep.snapshot, envelope.snapshot)
            assertEquals(prep.request, envelope.request)
        }

    @Test
    fun invalidHandoffIsBlockedBeforeSending() =
        runBlocking {
            val invalid: List<WatchPrep> =
                listOf(
                    WatchScenarios.missingRunId(),
                    WatchScenarios.mismatchedRunId(),
                    WatchScenarios.phoneWatchPrep(),
                    WatchScenarios.intervalPrep(),
                )

            invalid.forEach { prep ->
                val result = sender.send(prep.request, prep.snapshot)
                assertTrue("$prep", (result as? DomainResult.Failure)?.error is DomainError.Validation)
            }

            assertTrue(layer.receivedByWatch.isEmpty())
        }

    @Test
    fun incompatibleAckIsIgnoredAndCompatibleAckCompletesHandoff() =
        runBlocking {
            layer.autoAck = false
            val prep = WatchScenarios.watchPrep()

            val sending = async(Dispatchers.Default) { sender.send(prep.request, prep.snapshot) }
            waitUntil { layer.receivedByWatch.isNotEmpty() }
            layer.sendToPhone(WatchPrepAck(WatchScenarios.RUN_ID, protocolVersion = "2.0"))
            delay(100)
            assertTrue(sending.isActive)
            layer.sendToPhone(WatchPrepAck(WatchScenarios.RUN_ID))
            assertEquals(DomainResult.Success(Unit), withTimeout(2_000) { sending.await() })

            // 맞지 않는 version의 ACK만 오면 대기 시간이 지나 실패한다.
            val again = async(Dispatchers.Default) { sender.send(prep.request, prep.snapshot) }
            waitUntil { layer.receivedByWatch.size == 2 }
            layer.sendToPhone(WatchPrepAck(WatchScenarios.RUN_ID, protocolVersion = "2.0"))
            assertTrue(withTimeout(2_000) { again.await() } is DomainResult.Failure)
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
