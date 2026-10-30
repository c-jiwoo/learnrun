package com.learnrun.wear.run

import com.learnrun.core.data.watch.StoredWatchRun
import com.learnrun.core.data.watch.StoredWatchRunState
import com.learnrun.core.data.watch.WatchPrepReceiver
import com.learnrun.core.data.watch.WatchPrepStore
import com.learnrun.core.data.watch.WearCheckpoint
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.sensor.WearGpsState
import com.learnrun.wear.sensor.WearSensorSample
import com.learnrun.wear.storage.StoredWatchRunStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 013 US6: 화면 우선순위(복구 → 준비값 → 요약), 전송 대기 기록이 새 달리기를 막지 않음, 이어 가기·끝내기, 중간 저장, 완료 저장 복원. */
class WearRunControllerTest {
    @TempDir
    lateinit var dir: File

    private val startedAt: Instant = WatchScenarios.STARTED_AT
    private val clock = FixedClock(startedAt.plusSeconds(3_600), ZoneId.of("Asia/Seoul"))
    private val prepStore = FakePrepStore()
    private val store by lazy { StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY)) }
    private var finishedCalls = 0

    private fun envelope(
        runId: RunId = WatchScenarios.RUN_ID,
        at: Instant = startedAt,
    ): WatchPrepEnvelope = WatchScenarios.watchPrep(runId, at).let { WatchPrepEnvelope(it.request, it.snapshot, at.minusSeconds(30)) }

    private fun TestScope.controller(
        device: FakeDevice,
        records: StoredWatchRunStore = store,
    ) = WearRunController(
        prepReceiver = WatchPrepReceiver(prepStore, clock),
        store = records,
        device = device,
        clock = clock,
        scope = backgroundScope,
        onFinished = { finishedCalls++ },
    )

    private fun TestScope.device() = FakeDevice { testScheduler.currentTime * 1_000_000 }

    private fun completed(
        rejected: Boolean = false,
        runId: RunId = WatchScenarios.RUN_ID,
        at: Instant = startedAt,
    ): StoredWatchRun =
        StoredWatchRun(
            envelope(runId, at),
            at,
            StoredWatchRunState.COMPLETED,
            Tracking.empty().copy(
                endedAt = at.plusSeconds(600),
                elapsedMs = 600_000,
                movingMs = 600_000,
                trackingEndReason = TrackingEndReason.USER,
            ),
            null,
            rejected = rejected,
        )

    private fun recording(): StoredWatchRun {
        val checkpoint =
            WearCheckpoint(
                at = startedAt.plusSeconds(120),
                elapsedMs = 120_000,
                movingMs = 120_000,
                distanceMeters = 300.0,
                nextSplitIndex = 0,
                splitStartMovingMs = 0,
                currentContinuousMs = 120_000,
                maxContinuousMovingMs = 120_000,
                durationGoalAchieved = false,
                goalCompletedAt = null,
                pauseKind = null,
                paceCoachState = null,
            )
        return StoredWatchRun(
            envelope(),
            startedAt,
            StoredWatchRunState.RECORDING,
            Tracking.empty().copy(elapsedMs = 120_000, movingMs = 120_000, distanceMeters = 300.0),
            checkpoint,
        )
    }

    @Test
    fun `위치 권한이 없으면 GPS 준비 없이 권한 안내를 보이고 허용한 뒤 시작 화면으로 간다`() =
        runTest {
            // 보관 기록과 같은 runId의 준비값은 이미 쓴 것이라 시작 화면이 아니다. 새 번호로 준비한 달리기로 본다.
            prepStore.saved = envelope(runId = Id(UUID.randomUUID()))
            store.save(completed())
            val device = device().apply { locationGranted = false }
            val controller = controller(device)

            controller.refresh()
            runCurrent()

            assertEquals(WearRunUiState.NeedsLocation(pendingTransfers = 1), controller.state.value)
            assertEquals(0, device.prepared)
            assertTrue(controller.start() is DomainResult.Failure)
            assertEquals(0, device.started)

            device.locationGranted = true
            controller.refresh()
            runCurrent()

            assertTrue(controller.state.value is WearRunUiState.Ready)
            assertEquals(1, device.prepared)
        }

    @Test
    fun `위치 권한이 없어도 준비값이 없으면 준비 안내를 보인다`() =
        runTest {
            val device = device().apply { locationGranted = false }
            val controller = controller(device)

            controller.refresh()

            assertEquals(WearRunUiState.NoPrep(), controller.state.value)
        }

    @Test
    fun `전송 대기 기록이 있어도 준비값이 있으면 시작 화면이고 거절된 기록은 대기 수에 넣지 않는다`() =
        runTest {
            prepStore.saved = envelope(runId = Id(UUID.randomUUID()))
            store.save(completed())
            store.save(completed(rejected = true, runId = WatchScenarios.OTHER_RUN_ID, at = startedAt.plusSeconds(7_200)))
            val device = device()
            val controller = controller(device)

            controller.refresh()
            runCurrent()

            val ready = controller.state.value as WearRunUiState.Ready
            assertEquals(1, ready.pendingTransfers)
            assertEquals(1, device.prepared)
            // 준비가 이어지는 동안에는 화면을 여닫아도 GPS 준비를 쌓지 않는다.
            controller.refresh()
            runCurrent()
            assertEquals(1, device.prepared)
            assertEquals(listOf(true), device.locating)
        }

    @Test
    fun `화면이 열린 채 준비값을 받으면 바로 시작 화면으로 바뀌고 GPS 준비를 띄운다`() =
        runTest {
            val device = device()
            val controller = controller(device)
            controller.refresh()
            assertEquals(WearRunUiState.NoPrep(), controller.state.value)

            // router가 저장한 뒤 onPrepStored로 refresh를 부른다.
            assertTrue(WatchPrepReceiver(prepStore, clock).receive(envelope()) is DomainResult.Success)
            controller.refresh()
            runCurrent()

            assertEquals(envelope(), (controller.state.value as WearRunUiState.Ready).prep)
            assertEquals(1, device.prepared)
        }

    @Test
    fun `새 번호의 준비값이 오면 옛 준비값 대신 새 준비값으로 시작한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().also { it.gps.value = WearGpsState.READY }
            val controller = controller(device)
            controller.refresh()
            runCurrent()

            val newer = envelope(WatchScenarios.OTHER_RUN_ID).copy(sentAt = startedAt)
            assertTrue(WatchPrepReceiver(prepStore, clock).receive(newer) is DomainResult.Success)
            // 늦게 도착한 옛 준비값은 새 준비값을 덮지 않는다.
            assertTrue(WatchPrepReceiver(prepStore, clock).receive(envelope()) is DomainResult.Failure)
            controller.refresh()
            runCurrent()

            assertEquals(WatchScenarios.OTHER_RUN_ID, (controller.state.value as WearRunUiState.Ready).prep.snapshot.runId)
            assertEquals(1, device.prepared)
            assertTrue(controller.start() is DomainResult.Success)
            assertNotNull(store.get(WatchScenarios.OTHER_RUN_ID))
            controller.finish()
        }

    @Test
    fun `GPS 준비가 실패하면 쓸 수 없음으로 보이고 화면을 다시 열면 다시 준비한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().also { it.failPrepare = true }
            val controller = controller(device)
            controller.refresh()
            runCurrent()

            assertEquals(WearGpsState.UNAVAILABLE, (controller.state.value as WearRunUiState.Ready).gps)
            assertEquals(listOf(true, false), device.locating)
            assertTrue(controller.start() is DomainResult.Failure)

            device.failPrepare = false
            controller.refresh()
            runCurrent()
            assertEquals(2, device.prepared)
            device.gps.value = WearGpsState.READY
            runCurrent()
            assertEquals(WearGpsState.READY, (controller.state.value as WearRunUiState.Ready).gps)
        }

    @Test
    fun `준비 중 GPS를 쓸 수 없다고 나오면 화면을 다시 열 때 다시 준비한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()

            device.gps.value = WearGpsState.UNAVAILABLE
            runCurrent()
            assertEquals(WearGpsState.UNAVAILABLE, (controller.state.value as WearRunUiState.Ready).gps)

            controller.refresh()
            runCurrent()
            assertEquals(2, device.prepared)
        }

    @Test
    fun `60초 넘게 찾기만 하면 하늘이 보이는 곳 안내로 바꾸고 잡히면 시작할 수 있다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()

            advanceTimeBy(59_000)
            runCurrent()
            assertEquals(WearGpsState.SEARCHING, (controller.state.value as WearRunUiState.Ready).gps)
            advanceTimeBy(1_500)
            runCurrent()
            assertEquals(WearGpsState.SEARCHING_SLOW, (controller.state.value as WearRunUiState.Ready).gps)
            // 화면을 다시 열어도 안내가 찾는 중으로 돌아가지 않는다.
            controller.refresh()
            runCurrent()
            assertEquals(WearGpsState.SEARCHING_SLOW, (controller.state.value as WearRunUiState.Ready).gps)
            assertTrue(controller.start() is DomainResult.Failure)

            device.gps.value = WearGpsState.READY
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)
            controller.finish()
        }

    @Test
    fun `휴대폰+워치 측정 동안 GPS 준비를 멈추고 끝나면 다시 준비한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().also { it.gps.value = WearGpsState.READY }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertEquals(1, device.prepared)

            controller.onPhoneMeasurement(active = true)
            controller.discardUsedPrep(WatchScenarios.OTHER_RUN_ID)
            runCurrent()
            // 측정 중에는 다시 열어도 준비하지 않고 워치만 시작도 막는다.
            controller.refresh()
            runCurrent()
            assertEquals(1, device.prepared)
            assertEquals(listOf(true, false), device.locating)
            assertTrue(controller.start() is DomainResult.Failure)

            controller.onPhoneMeasurement(active = false)
            runCurrent()

            assertEquals(2, device.prepared)
            assertEquals(envelope(), (controller.state.value as WearRunUiState.Ready).prep)
            assertTrue(controller.start() is DomainResult.Success)
            controller.finish()
        }

    @Test
    fun `휴대폰+워치 측정이 같은 번호를 쓰면 그 준비값은 지운다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()

            controller.onPhoneMeasurement(active = true)
            // 시작이 성공하기 전에는 준비값을 지우지 않는다.
            assertEquals(envelope(), prepStore.saved)
            controller.discardUsedPrep(WatchScenarios.RUN_ID)
            controller.onPhoneMeasurement(active = false)
            runCurrent()

            assertNull(prepStore.saved)
            assertEquals(WearRunUiState.NoPrep(), controller.state.value)
            assertEquals(1, device.prepared)
        }

    @Test
    fun `기록 중이던 보관 기록이 있으면 복구 질문이 준비값보다 먼저다`() =
        runTest {
            prepStore.saved = envelope()
            store.save(recording())
            val controller = controller(device())

            controller.refresh()

            val recovery = controller.state.value as WearRunUiState.Recovery
            assertEquals(300.0, recovery.prompt.distanceMeters)
            assertEquals(startedAt.plusSeconds(120), recovery.prompt.lastCheckpointAt)
        }

    @Test
    fun `준비값이 없고 끝난 기록만 있으면 요약을 보이고 둘 다 없으면 준비 안내를 보인다`() =
        runTest {
            val controller = controller(device())
            controller.refresh()
            assertEquals(WearRunUiState.NoPrep(0), controller.state.value)

            store.save(completed())
            controller.refresh()

            assertTrue(controller.state.value is WearRunUiState.Summary)
        }

    @Test
    fun `이어 가면 중간 저장 지점부터 달리고 끝내면 그 지점에서 끝낸 것으로 보관한다`() =
        runTest {
            store.save(recording())
            val device = device()
            val continued = controller(device)
            continued.refresh()

            continued.recover(continueRun = true)
            runCurrent()

            val running = continued.state.value as WearRunUiState.Running
            assertEquals(300.0, running.snapshot.distanceMeters)
            assertEquals(1, device.started)
            continued.finish()
            runCurrent()
            assertEquals(StoredWatchRunState.COMPLETED, store.get(WatchScenarios.RUN_ID)?.state)

            store.save(recording())
            val discarded = controller(device)
            discarded.refresh()
            discarded.recover(continueRun = false)
            runCurrent()

            val saved = store.get(WatchScenarios.RUN_ID)!!
            assertEquals(StoredWatchRunState.COMPLETED, saved.state)
            assertEquals(startedAt.plusSeconds(120), saved.tracking.endedAt)
            assertEquals(TrackingEndReason.APP_EXIT, saved.tracking.trackingEndReason)
            assertEquals(2, finishedCalls)
        }

    @Test
    fun `GPS가 잡힌 뒤 시작하면 중간 저장하고 완료 뒤 같은 준비로 다시 시작하지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertTrue(controller.start() is DomainResult.Failure)

            device.gps.value = WearGpsState.READY
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)
            assertEquals(1, device.started)
            assertEquals(listOf(true), device.keepAlive)

            advanceTimeBy(10_600)
            runCurrent()
            val checkpoint = store.get(WatchScenarios.RUN_ID)!!.checkpoint
            assertNotNull(checkpoint)
            assertTrue(checkpoint!!.elapsedMs >= 10_000)

            // 파일이 읽기 실패로 지워져도 완료 저장은 메모리 값으로 다시 쓴다.
            store.delete(WatchScenarios.RUN_ID)
            controller.finish()
            runCurrent()

            val saved = store.get(WatchScenarios.RUN_ID)!!
            assertEquals(StoredWatchRunState.COMPLETED, saved.state)
            assertNotNull(saved.tracking.endedAt)
            assertNull(saved.checkpoint)
            assertEquals(listOf(true, false), device.keepAlive)
            assertTrue(controller.state.value is WearRunUiState.Summary)
            assertTrue(controller.start() is DomainResult.Failure)
            assertEquals(saved, store.get(WatchScenarios.RUN_ID))
            assertEquals(1, device.started)
            assertEquals(1, finishedCalls)
        }

    @Test
    fun `전송 ACK로 원본을 지우고 앱이 다시 떠도 같은 준비는 시작할 수 없다`() =
        runTest {
            prepStore.saved = envelope()
            store.save(completed())
            store.delete(WatchScenarios.RUN_ID)
            val reloadedStore = StoredWatchRunStore(File(dir, StoredWatchRunStore.DIRECTORY))
            val device = device().also { it.gps.value = WearGpsState.READY }
            val reopened = controller(device, reloadedStore)

            reopened.refresh()
            runCurrent()

            assertEquals(WearRunUiState.NoPrep(0), reopened.state.value)
            assertTrue(reopened.start() is DomainResult.Failure)
            assertEquals(0, device.started)
        }

    @Test
    fun `사용한 준비가 재전송돼도 막고 휴대폰에서 새 번호로 준비하면 같은 날 다시 시작한다`() =
        runTest {
            store.save(completed())
            store.delete(WatchScenarios.RUN_ID)
            val receiver = WatchPrepReceiver(prepStore, clock)
            assertTrue(receiver.receive(envelope()) is DomainResult.Success)
            val device = device().also { it.gps.value = WearGpsState.READY }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertTrue(controller.start() is DomainResult.Failure)

            assertTrue(receiver.receive(envelope(WatchScenarios.OTHER_RUN_ID)) is DomainResult.Success)
            controller.refresh()
            runCurrent()

            assertTrue(controller.start() is DomainResult.Success)
            assertNotNull(store.get(WatchScenarios.OTHER_RUN_ID))
            assertNull(store.get(WatchScenarios.RUN_ID))
            assertEquals(1, device.started)
            controller.finish()
        }

    @Test
    fun `시작 화면을 연 뒤 같은 번호의 기록이 생겨도 덮어쓰지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().also { it.gps.value = WearGpsState.READY }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertTrue(controller.state.value is WearRunUiState.Ready)
            val original = completed()
            store.save(original)

            assertTrue(controller.start() is DomainResult.Failure)

            assertEquals(original, store.get(WatchScenarios.RUN_ID))
            assertEquals(0, device.started)
        }

    @Test
    fun `센서 시작이 실패하면 아직 사용하지 않은 준비로 다시 시도할 수 있다`() =
        runTest {
            prepStore.saved = envelope()
            val device =
                device().also {
                    it.gps.value = WearGpsState.READY
                    it.failStart = true
                }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertTrue(controller.start() is DomainResult.Failure)
            assertNull(store.get(WatchScenarios.RUN_ID))
            assertFalse(controller.isRunning)

            device.failStart = false
            assertTrue(controller.start() is DomainResult.Success)
            assertTrue(controller.isRunning)
            controller.finish()
        }

    @Test
    fun `초기 기록을 저장하지 못하면 센서를 시작하지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val blocked = File(dir, "blocked").also { it.writeText("not a directory") }
            val device = device().also { it.gps.value = WearGpsState.READY }
            val controller = controller(device, StoredWatchRunStore(blocked))
            controller.refresh()
            runCurrent()

            assertTrue(controller.start() is DomainResult.Failure)

            assertEquals(0, device.started)
            assertFalse(controller.isRunning)
        }

    private class FakePrepStore : WatchPrepStore {
        var saved: WatchPrepEnvelope? = null

        override suspend fun read(): DomainResult<WatchPrepEnvelope?> = DomainResult.Success(saved)

        override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> {
            saved = envelope
            return DomainResult.Success(Unit)
        }

        override suspend fun clear(): DomainResult<Unit> {
            saved = null
            return DomainResult.Success(Unit)
        }
    }

    private class FakeDevice(
        private val nanos: () -> Long,
    ) : WearRunDevice {
        val gps = MutableStateFlow(WearGpsState.SEARCHING)
        var locationGranted = true
        var prepared = 0
        var started = 0
        var failStart = false
        var failPrepare = false
        val keepAlive = mutableListOf<Boolean>()
        val locating = mutableListOf<Boolean>()
        val haptics = mutableListOf<WearHaptic>()

        override val gpsState: StateFlow<WearGpsState> get() = gps

        override fun locations(): Flow<LocationFix> = MutableSharedFlow()

        override fun speeds(): Flow<Pair<Long, Double>> = MutableSharedFlow()

        override fun samples(): Flow<WearSensorSample> = MutableSharedFlow()

        override fun hasLocationPermission(): Boolean = locationGranted

        override suspend fun prepare() {
            prepared++
            if (failPrepare) {
                gps.value = WearGpsState.UNAVAILABLE
                error("prepare rejected")
            }
        }

        override suspend fun start() {
            if (failStart) error("sensor start rejected")
            started++
        }

        override suspend fun pause() = Unit

        override suspend fun resume() = Unit

        override suspend fun end() = Unit

        override fun elapsedRealtimeNanos(): Long = nanos()

        override fun vibrate(haptic: WearHaptic) {
            haptics += haptic
        }

        override fun keepAlive(on: Boolean) {
            keepAlive += on
        }

        override fun keepLocating(on: Boolean) {
            locating += on
        }
    }
}
