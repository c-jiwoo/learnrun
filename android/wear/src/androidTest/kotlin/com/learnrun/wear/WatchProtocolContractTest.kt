package com.learnrun.wear

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.StoredWatchPrepStore
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchPrepAck
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.connection.WearClockSync
import com.learnrun.wear.connection.WearMeasurement
import com.learnrun.wear.connection.WearMessageRouter
import com.learnrun.wear.connection.WearPhoneOutbox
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
 * 끝낸 기록의 재전송(같은 기록을 다시 보냄)은 US6(MR !177)이 dev에 들어온 뒤 `WearRunTransferSender`로 더한다.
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
            val result = receiveFromPhone(envelope(WatchScenarios.watchPrep()).copy(protocolVersion = "2.0"))

            assertTrue(result.isFailure)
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
                assertTrue("$prep", receiveFromPhone(envelope(prep)).isFailure)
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

    private fun <T> DomainResult<T>.getOrNull(): T? = (this as? DomainResult.Success)?.value
}
