package com.learnrun.wear

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRecordAckResult
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.domain.watch.WatchRunRecord
import com.learnrun.core.domain.watch.WatchRunRecordAck
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.connection.WearClockSync
import com.learnrun.wear.connection.WearMeasurement
import com.learnrun.wear.connection.WearMessageRouter
import com.learnrun.wear.connection.WearPhoneOutbox
import com.learnrun.wear.connection.WearRunTransferSender
import com.learnrun.wear.storage.StoredWatchRunStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.ZoneId

/**
 * T044 워치 쪽 protocol 계약. phone이 보낸 바이트를 실제 코덱으로 풀어 [WearMessageRouter]에 넣고 워치 파일 저장소를 쓴다.
 *
 * - protocol version이 맞지 않는 준비값은 저장도 ACK도 하지 않는다.
 * - 같은 `(runId, commandSeq)` 명령은 DUPLICATE로 답하고 센서를 다시 조작하지 않는다(재전송 멱등성).
 * - 정상 005 handoff는 저장돼 시작 때 읽히고, ID 불일치·PHONE_WATCH 준비는 거절한다.
 *
 * - 끝낸 기록은 phone SAVED ACK 전까지 같은 runId로 다시 보내고, ACK 뒤에만 보관 파일을 지운다.
 */
@RunWith(AndroidJUnit4::class)
class WatchProtocolContractTest {
    private val clock = FixedClock(WatchScenarios.STARTED_AT, ZoneId.of("Asia/Seoul"))
    private lateinit var dir: File
    private lateinit var store: StoredWatchPrepStore
    private val sent = mutableListOf<WatchMessage>()
    private val sensorCalls = mutableListOf<String>()
    private val applier = WatchCommandApplier()
    private lateinit var router: WearMessageRouter

    @Before
    fun setUp() {
        dir =
            File(ApplicationProvider.getApplicationContext<android.content.Context>().filesDir, "contract-test").apply {
                deleteRecursively()
                mkdirs()
            }
        store = StoredWatchPrepStore(dir)
        router =
            WearMessageRouter(
                applier = applier,
                measurement =
                    object : WearMeasurement {
                        override suspend fun start() {
                            sensorCalls += "start"
                        }

                        override suspend fun pause() {
                            sensorCalls += "pause"
                        }

                        override suspend fun resume() {
                            sensorCalls += "resume"
                        }

                        override suspend fun end() {
                            sensorCalls += "end"
                        }
                    },
                outbox = WearPhoneOutbox { sent += it },
                clockSync = WearClockSync { 0L },
                elapsedRealtimeNanos = { 0L },
                prepReceiver = WatchPrepReceiver(store, clock),
            )
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    // phone 코덱으로 바이트를 만들고 워치 코덱으로 다시 읽는다. 실제 Data Layer와 같은 경로다.
    private suspend fun receiveFromPhone(message: WatchMessage): Result<Unit> =
        runCatching { router.onMessage(checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(message))))) }

    private fun envelope(prep: com.learnrun.core.fixtures.watch.WatchPrep) =
        WatchPrepEnvelope(prep.request, prep.snapshot, WatchScenarios.STARTED_AT)

    @Test
    fun incompatibleProtocolVersionIsNeitherStoredNorAcked() =
        runBlocking {
            // 거절은 예외 없이 로그만 남기고 ACK하지 않는다. phone은 ACK를 못 받아 실패로 본다.
            receiveFromPhone(envelope(WatchScenarios.watchPrep()).copy(protocolVersion = "2.0"))

            assertTrue(sent.isEmpty())
            assertNull(store.read().getOrNull())
        }

    @Test
    fun validHandoffIsStoredAckedAndLoadableForStart() =
        runBlocking {
            val prep = WatchScenarios.watchPrep()

            receiveFromPhone(envelope(prep)).getOrThrow()

            assertEquals(listOf<WatchMessage>(WatchPrepAck(WatchScenarios.RUN_ID)), sent)
            val loaded = WatchPrepReceiver(StoredWatchPrepStore(dir), clock).loadForStart()
            assertEquals(WatchScenarios.RUN_ID, (loaded as DomainResult.Success).value.snapshot.runId)
            assertTrue(sensorCalls.isEmpty())
        }

    @Test
    fun invalidHandoffIsRejectedWithoutStoring() =
        runBlocking {
            listOf(WatchScenarios.mismatchedRunId(), WatchScenarios.phoneWatchPrep(), WatchScenarios.intervalPrep()).forEach { prep ->
                // 코덱이 거르든 수신기가 거르든 항목마다 ACK도 저장도 없어야 한다.
                receiveFromPhone(envelope(prep))
                assertTrue("$prep", sent.isEmpty())
                assertNull("$prep", store.read().getOrNull())
            }

            assertTrue(sent.isEmpty())
            assertNull(store.read().getOrNull())
            assertTrue(WatchPrepReceiver(StoredWatchPrepStore(dir), clock).loadForStart() is DomainResult.Failure)
        }

    @Test
    fun resentCommandIsAcknowledgedAsDuplicateWithoutTouchingSensor() =
        runBlocking {
            val start = WatchRunCommand(WatchScenarios.RUN_ID, 1, WatchRunCommandType.START_MEASUREMENT)

            receiveFromPhone(start).getOrThrow()
            receiveFromPhone(start).getOrThrow()
            receiveFromPhone(WatchRunCommand(WatchScenarios.RUN_ID, 2, WatchRunCommandType.FINISH)).getOrThrow()

            assertEquals(listOf("start", "end"), sensorCalls)
            assertEquals(
                listOf(WatchCommandResult.APPLIED, WatchCommandResult.DUPLICATE, WatchCommandResult.APPLIED),
                sent.filterIsInstance<WatchCommandAck>().map { it.result },
            )
        }

    @Test
    fun finishedRecordIsResentWithSameRunIdUntilSavedAck() =
        runBlocking {
            val runStore = StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY))
            val records = mutableListOf<WatchRunRecord>()
            val sender =
                WearRunTransferSender(
                    WearPhoneOutbox { message ->
                        // phone이 받는 바이트를 다시 읽는다.
                        records += checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(message)))) as WatchRunRecord
                    },
                    runStore,
                    clock,
                )
            val prep = WatchScenarios.watchPrep()
            val tracking =
                Tracking.empty().copy(
                    endedAt = WatchScenarios.STARTED_AT.plusSeconds(600),
                    elapsedMs = 600_000,
                    movingMs = 600_000,
                    distanceMeters = 2_000.0,
                    trackingEndReason = TrackingEndReason.USER,
                    trackingRuleVersion = "tracking-1",
                )
            runStore.save(StoredWatchRun(envelope(prep), WatchScenarios.STARTED_AT, StoredWatchRunState.COMPLETED, tracking, null))

            assertEquals(1, sender.flush())
            // ACK를 못 받았으니 재연결 때 같은 기록을 다시 보낸다.
            assertEquals(1, sender.flush(force = true))
            assertEquals(listOf(WatchScenarios.RUN_ID, WatchScenarios.RUN_ID), records.map { it.runId })
            assertEquals(records[0], records[1])
            assertTrue(runStore.get(WatchScenarios.RUN_ID) != null)

            sender.onAck(WatchRunRecordAck(WatchScenarios.RUN_ID, WatchRecordAckResult.SAVED))

            assertNull(runStore.get(WatchScenarios.RUN_ID))
            assertEquals(0, sender.flush(force = true))
        }

    private fun <T> DomainResult<T>.getOrNull(): T? = (this as? DomainResult.Success)?.value
}
