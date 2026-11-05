package com.learnrun.app.watch

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.PhoneWatchPrepSender
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.data.watch.WatchMessageOutbox
import com.learnrun.core.data.watch.WatchRecordImporter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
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
 * - 워치 종료 기록은 005가 준 같은 runId로 001에 한 건만 저장하고, 같은 기록을 다시 받아도 새로 만들지 않으며, version이 맞지 않으면 REJECTED다.
 */
@RunWith(AndroidJUnit4::class)
class WatchProtocolContractTest {
    private val layer = FakeWatchDataLayer()
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private val scope = CoroutineScope(Dispatchers.Default)
    private val owner =
        com.learnrun.core.domain.model
            .Id(java.util.UUID.fromString("7a1c2e3d-4b5f-4a6e-9d8c-000000000044"))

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
                    WatchScenarios.assessmentPrep(),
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

    @Test
    fun watchRecordIsSavedOnceWithSameRunIdAndIncompatibleRecordIsRejected() =
        runBlocking {
            val runs =
                InMemoryRunRepository(
                    owner,
                    FixedClock(WatchScenarios.STARTED_AT.plusSeconds(3_600), ZoneId.of("Asia/Seoul")),
                    RandomIdGenerator,
                )
            val importer = WatchRecordImporter(runs)

            val first = importer.import(watchRecord())
            val resent = importer.import(watchRecord())
            val incompatible = importer.import(watchRecord(runId = WatchScenarios.OTHER_RUN_ID, protocolVersion = "2.0"))

            assertEquals(DomainResult.Success(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED)), first)
            assertEquals(first, resent)
            assertEquals(DomainResult.Success(WatchRunRecordAck(WatchScenarios.OTHER_RUN_ID, WatchRecordAckResult.REJECTED)), incompatible)
            val saved = runs.records()
            assertEquals(listOf(WatchScenarios.RUN_ID), saved.map { it.id })
            assertEquals(RunMode.WATCH, saved.single().mode)
            assertEquals(WatchScenarios.RUN_ID, saved.single().start.runId)
            assertEquals(2_000.0, saved.single().tracking.distanceMeters, 0.0)
        }

    /** 005가 준 runId·snapshot으로 10분 달린 WATCH 기록. 실제 Data Layer처럼 코덱 바이트를 거친다. */
    private fun watchRecord(
        runId: com.learnrun.core.domain.model.RunId = WatchScenarios.RUN_ID,
        startedAt: java.time.Instant = WatchScenarios.STARTED_AT,
        protocolVersion: String = com.learnrun.core.domain.watch.WatchProtocol.VERSION,
    ): WatchRunRecord {
        val prep = WatchScenarios.watchPrep(runId, startedAt)
        val tracking =
            Tracking.empty().copy(
                endedAt = startedAt.plusSeconds(600),
                elapsedMs = 600_000,
                movingMs = 600_000,
                distanceMeters = 2_000.0,
                trackingEndReason = TrackingEndReason.USER,
                trackingRuleVersion = "tracking-1",
            )
        val record =
            WatchRunRecord(WatchPrepEnvelope(prep.request, prep.snapshot, startedAt.minusSeconds(30)), startedAt, tracking, protocolVersion)
        return checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(record)))) as WatchRunRecord
    }

    private suspend fun waitUntil(condition: () -> Boolean) =
        withTimeout(5_000) {
            while (!condition()) delay(10)
        }
}
