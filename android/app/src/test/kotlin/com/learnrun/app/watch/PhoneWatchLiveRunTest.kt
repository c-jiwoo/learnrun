package com.learnrun.app.watch

import android.app.Application
import com.learnrun.core.data.watch.PhoneWatchSessionBridge
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.data.watch.WatchMessageInbox
import com.learnrun.core.data.watch.WatchMessageOutbox
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * T019: PHONE_WATCH 시작부터 001 심박·케이던스 저장까지(013 US2, contracts/watch-live.md).
 * 실제 006 controller·엔진·Room과 실제 013 bridge·[WatchLiveDataSource]를 잇고 Data Layer만 워치 대역으로 바꾼다.
 * 엔진이 실제 시간으로 돌아 몇 초 걸린다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PhoneWatchLiveRunTest {
    private val userId = Id(UUID.fromString("00000000-0013-4000-8000-000000000219"))
    private val harness =
        RunControllerHarness(RuntimeEnvironment.getApplication(), userId, seed = 219, monotonic = RunControllerHarness.REAL_MONOTONIC)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val watch = FakeWatchPeer { harness.monotonic.elapsedRealtimeNanos() }

    @Before
    fun setUp() = runBlocking { harness.open() }

    @After
    fun tearDown() =
        runBlocking {
            scope.cancel()
            harness.close()
        }

    @Test(timeout = 60_000)
    fun `휴대폰+워치로 달리면 워치 심박·케이던스가 실시간으로 들어오고 기록에 남는다`() =
        runBlocking {
            val live = WatchLiveDataSource(watch)
            val profiles = InMemoryProfileRepository(userId, harness.clock, harness.ids)
            val bridge = PhoneWatchSessionBridge(watch, watch, live, profiles, harness.ids, harness.monotonic::elapsedRealtimeNanos)
            bridge.start(harness.holder, scope)
            val controller = harness.controller(starter = bridge, watchLive = live)

            val result = controller.start(harness.intervalRequest())

            assertTrue("$result", result is DomainResult.Success)
            val runId = requireNotNull(result.getOrNull())
            assertEquals(
                RunMode.PHONE_WATCH,
                harness.runs
                    .observe(runId)
                    .first()!!
                    .mode,
            )
            assertTrue(watch.sent.first() is WatchClockPing)
            val streaming = scope.launch { watch.stream(runId) }
            val snapshot = withTimeout(15_000) { harness.holder.snapshot.first { it?.heartRateBpm != null }!! }
            assertEquals(CadenceSource.WATCH, snapshot.cadenceSource)
            assertFalse(snapshot.watchStartFailed)
            delay(2_000)

            assertEquals(DomainResult.Success(Unit), controller.finish())
            streaming.cancel()
            withTimeout(10_000) { while (WatchRunCommandType.FINISH !in watch.commands) delay(50) }

            val saved = harness.runs.observe(runId).first()!!
            val heartRates = requireNotNull(saved.tracking.heartRateSamples)
            assertTrue("심박이 저장되지 않았다", heartRates.isNotEmpty())
            assertTrue(heartRates.all { it.source == HeartRateSource.WATCH_LIVE && it.trusted })
            assertEquals(listOf(WatchRunCommandType.START_MEASUREMENT, WatchRunCommandType.FINISH), watch.commands)
        }

    /** phone 송수신을 함께 흉내 내는 워치. 시각 보정에 같은 시계로 답하고 명령은 실제 적용 규칙으로 ACK한다. */
    private class FakeWatchPeer(
        private val now: () -> Long,
    ) : WatchMessageOutbox,
        WatchMessageInbox {
        val sent = mutableListOf<WatchMessage>()
        private val applier = WatchCommandApplier()
        private val inbox = MutableSharedFlow<WatchMessage>(extraBufferCapacity = 64)

        val commands: List<WatchRunCommandType> get() = synchronized(sent) { sent.filterIsInstance<WatchRunCommand>().map { it.type } }

        override fun messages(): Flow<WatchMessage> = inbox

        override suspend fun send(message: WatchMessage): DomainResult<Unit> {
            synchronized(sent) { sent += message }
            when (message) {
                is WatchClockPing -> inbox.emit(WatchClockPong(message.phoneSentNanos, now(), now()))
                is WatchRunCommand -> inbox.emit(applier.apply(message))
                else -> Unit
            }
            return DomainResult.Success(Unit)
        }

        // 1초마다 심박·케이던스 한 묶음. 워치 시각은 phone과 같은 시계라 보정값은 0에 가깝다.
        suspend fun stream(runId: Id) {
            var seq = 0L
            while (true) {
                inbox.emit(WatchLivePacket(runId, seq, now(), cadenceSpm = 172.0, heartRateBpm = 140 + (seq % 5).toInt(), trusted = true))
                seq++
                delay(1_000)
            }
        }
    }
}
