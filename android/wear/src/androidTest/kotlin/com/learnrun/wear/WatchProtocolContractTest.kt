package com.learnrun.wear

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.connection.WearClockSync
import com.learnrun.wear.connection.WearMeasurement
import com.learnrun.wear.connection.WearMessageRouter
import com.learnrun.wear.connection.WearPhoneOutbox
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T044 워치 쪽 protocol 계약. phone이 보낸 바이트를 실제 코덱으로 풀어 [WearMessageRouter]에 넣는다.
 *
 * - 같은 `(runId, commandSeq)` 명령은 DUPLICATE로 답하고 센서를 다시 조작하지 않는다(재전송 멱등성).
 */
@RunWith(AndroidJUnit4::class)
class WatchProtocolContractTest {
    private val sent = mutableListOf<WatchMessage>()
    private val sensorCalls = mutableListOf<String>()
    private val applier = WatchCommandApplier()
    private lateinit var router: WearMessageRouter

    @Before
    fun setUp() {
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
            )
    }

    // phone 코덱으로 바이트를 만들고 워치 코덱으로 다시 읽는다. 실제 Data Layer와 같은 경로다.
    private suspend fun receiveFromPhone(message: WatchMessage): Result<Unit> =
        runCatching { router.onMessage(checkNotNull(WatchMessageCodec.decode(checkNotNull(WatchMessageCodec.encode(message))))) }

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
}
