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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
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
    @Test
    fun `실패 후 화면 갱신과 전송 완료는 재시도 없이 준비를 반복하지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { failPrepare = true }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.failPrepare = false
            controller.refresh()
            controller.onTransferred()
            runCurrent()
            assertEquals(1, device.prepared)
            assertEquals(WearGpsState.FAILED, (controller.state.value as WearRunUiState.Ready).gps)
            controller.retryPreparation()
            runCurrent()
            assertEquals(2, device.prepared)
        }

    @Test
    fun `phone이 다른 계정으로 바뀌면 이전 계정 준비값과 준비 화면을 지운다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            prepStore.saved = envelope().copy(ownerId = owner)
            val controller = controller(device())
            controller.refresh()
            runCurrent()
            assertTrue(controller.state.value is WearRunUiState.Ready)

            // 같은 계정이면 그대로 둔다.
            controller.onAccountState(owner)
            assertTrue(controller.state.value is WearRunUiState.Ready)

            controller.onAccountState(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000416")))
            runCurrent()
            assertNull(prepStore.saved)
            assertTrue(controller.state.value is WearRunUiState.NoPrep)
        }

    @Test
    fun `달리는 중에는 phone 계정이 바뀌어도 준비값을 지우지 않는다`() =
        runTest {
            val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            prepStore.saved = envelope().copy(ownerId = owner)
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.gps.value = WearGpsState.READY
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)

            controller.onAccountState(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000416")))

            // 진행 중 기록은 시작한 준비값의 계정으로 보낸다.
            assertEquals(owner, prepStore.saved?.ownerId)
            assertTrue(controller.isRunning)
            controller.finish()
        }

    @Test
    fun `위치를 켜고 화면으로 복귀하면 준비를 시작한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { locationEnabled = false }
            val controller = controller(device)
            controller.refresh()
            device.locationEnabled = true
            controller.refresh()
            runCurrent()
            assertEquals(1, device.prepared)
            assertEquals(WearGpsState.SEARCHING, (controller.state.value as WearRunUiState.Ready).gps)
        }

    @Test
    fun `측정 서비스 승격 실패는 준비 서비스를 해제하고 실패 기록을 폐기한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { failKeepAlive = true }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.gps.value = WearGpsState.READY
            runCurrent()
            assertTrue(controller.start() is DomainResult.Failure)
            assertEquals(listOf(true, false), device.locating)
            assertTrue(device.keepAlive.isEmpty())
            assertEquals(0, device.started)
            assertFalse(controller.isRunning)
            assertNull(store.get(WatchScenarios.RUN_ID))
            assertEquals(WearGpsState.FAILED, (controller.state.value as WearRunUiState.Ready).gps)
        }

    @Test
    fun `준비에서 측정으로 인계한 뒤 시작 취소는 양쪽 서비스를 놓는다`() =
        runTest {
            prepStore.saved = envelope()
            val waiting = CompletableDeferred<Unit>()
            val device = device().apply { startWait = waiting }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.gps.value = WearGpsState.READY
            runCurrent()
            val starting = async { controller.start() }
            runCurrent()
            assertEquals(0, device.ended)
            assertEquals(listOf(true, false), device.locating)
            assertEquals(listOf(true), device.keepAlive)
            starting.cancel()
            starting.join()
            assertEquals(listOf(true, false), device.keepAlive)
            assertEquals(1, device.ended)
            assertFalse(controller.isRunning)
            assertNull(store.get(WatchScenarios.RUN_ID))
        }

    @Test
    fun `화면이 안 보일 때 받은 준비값은 위치 서비스를 잡지 않고 화면이 보이면 GPS 준비를 시작한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { visible = false }
            val controller = controller(device)

            controller.refresh()
            runCurrent()
            assertTrue(controller.state.value is WearRunUiState.Ready)
            assertEquals(0, device.prepared)
            assertTrue(device.locating.isEmpty())

            device.visible = true
            controller.refresh()
            runCurrent()
            assertEquals(1, device.prepared)
            assertEquals(listOf(true), device.locating)
        }

    @Test
    fun `준비 요청 중 위치를 끄고 실패하면 위치 꺼짐을 유지한다`() =
        runTest {
            prepStore.saved = envelope()
            val waiting = CompletableDeferred<Unit>()
            val device =
                device().apply {
                    prepareWait = waiting
                    failPrepare = true
                }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.locationEnabled = false
            waiting.complete(Unit)
            runCurrent()
            assertEquals(WearGpsState.LOCATION_OFF, (controller.state.value as WearRunUiState.Ready).gps)
        }

    @Test
    fun `GPS 준비 실패는 자원을 놓고 명시적 재시도로 복구한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { failPrepare = true }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertEquals(WearGpsState.FAILED, (controller.state.value as WearRunUiState.Ready).gps)
            assertEquals(listOf(true, false), device.locating)
            assertEquals(1, device.ended)
            device.failPrepare = false
            controller.retryPreparation()
            runCurrent()
            assertEquals(2, device.prepared)
            assertEquals(WearGpsState.SEARCHING, (controller.state.value as WearRunUiState.Ready).gps)
        }

    @Test
    fun `서비스 승격 실패는 GPS 준비를 호출하지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { failGpsService = true }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertEquals(0, device.prepared)
            assertEquals(WearGpsState.FAILED, (controller.state.value as WearRunUiState.Ready).gps)
        }

    @Test
    fun `위치가 꺼졌으면 준비하지 않고 켠 뒤 재시도한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { locationEnabled = false }
            val controller = controller(device)
            controller.refresh()
            assertEquals(WearGpsState.LOCATION_OFF, (controller.state.value as WearRunUiState.Ready).gps)
            assertEquals(0, device.prepared)
            device.locationEnabled = true
            controller.retryPreparation()
            runCurrent()
            assertEquals(1, device.prepared)
        }

    @Test
    fun `60초 GPS 탐색은 지연 안내로 바꾸고 수신되면 시작 가능해진다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(WearGpsState.SEARCHING_SLOW, (controller.state.value as WearRunUiState.Ready).gps)
            assertTrue(controller.start() is DomainResult.Failure)
            device.gps.value = WearGpsState.READY
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)
            assertEquals(listOf(true, false), device.locating)
            assertEquals(listOf(true), device.keepAlive)
            controller.finish()
        }

    @Test
    fun `대기 중인 GPS 준비를 취소 정리한 뒤 휴대폰과 함께로 전환한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device().apply { prepareWait = CompletableDeferred() }
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            val entering = async { controller.enterPhoneWatch() }
            runCurrent()
            assertTrue(entering.await() is DomainResult.Success)
            assertEquals(1, device.ended)
            assertEquals(listOf(true, false), device.locating)
            assertTrue(controller.state.value is WearRunUiState.NoPrep)
            controller.leavePhoneWatch()
            controller.retryPreparation()
            runCurrent()
            assertTrue(controller.state.value is WearRunUiState.NoPrep)
            assertEquals(1, device.prepared)
        }

    @Test
    fun `등록 실패 상태는 GPS 준비 서비스를 정리하고 다시 준비할 수 있다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.gps.value = WearGpsState.FAILED
            runCurrent()
            assertEquals(listOf(true, false), device.locating)
            device.gps.value = WearGpsState.SEARCHING
            controller.retryPreparation()
            runCurrent()
            assertEquals(2, device.prepared)
        }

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
            // 화면을 여닫아도 GPS 준비는 한 번만 띄운다.
            controller.refresh()
            runCurrent()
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
    fun `버티기에서 일시정지가 30초 이어지면 진동으로 알리고 러닝을 끝내 보관한다`() =
        runTest {
            // 006 FR-044(2026-11-12): "워치만"은 진동으로만 알리고 30초에 자동 종료한다.
            val base = envelope()
            prepStore.saved =
                base.copy(
                    snapshot =
                        base.snapshot.copy(
                            journeyId = com.learnrun.core.fixtures.tracking.TrackingStarts.LADDER_ID,
                            journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                            stageRuleVersion = "stage-2.0.0",
                        ),
                )
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.gps.value = WearGpsState.READY
            runCurrent()
            val started = controller.start()
            assertTrue(started is DomainResult.Success, started.toString())
            advanceTimeBy(5_000)
            runCurrent()

            controller.pause()
            advanceTimeBy(29_000)
            runCurrent()
            assertEquals(0, finishedCalls)
            assertEquals(WearHaptic.REST_STARTED, device.haptics.first())
            advanceTimeBy(2_000)
            runCurrent()

            val saved = store.get(WatchScenarios.RUN_ID)!!
            assertEquals(StoredWatchRunState.COMPLETED, saved.state)
            assertEquals(com.learnrun.core.domain.model.run.TrackingEndReason.PAUSE_TIMEOUT, saved.tracking.trackingEndReason)
            assertEquals(5, device.haptics.count { it == WearHaptic.REST_COUNTDOWN })
            assertEquals(WearHaptic.REST_TIMED_OUT, device.haptics.last())
            assertTrue(controller.state.value is WearRunUiState.Summary, controller.state.value.toString())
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
            controller.retryPreparation()
            runCurrent()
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

    @Test
    fun `휴대폰과 함께 시작하면 이전 준비를 비우고 종료와 재진입에도 GPS 준비가 남지 않는다`() =
        runTest {
            prepStore.saved = envelope(runId = Id(UUID.randomUUID()))
            store.save(completed())
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            assertTrue(controller.state.value is WearRunUiState.Ready)

            assertTrue(controller.enterPhoneWatch() is DomainResult.Success)
            assertNull(prepStore.saved)
            assertEquals(WearRunUiState.NoPrep(1), controller.state.value)
            device.gps.value = WearGpsState.READY
            runCurrent()
            controller.refresh()
            controller.onTransferred()
            assertEquals(WearRunUiState.NoPrep(1), controller.state.value)
            assertNotNull(store.get(WatchScenarios.RUN_ID))

            controller.leavePhoneWatch()
            assertEquals(WearRunUiState.NoPrep(1), controller.state.value)
            val reopened = controller(device)
            reopened.refresh()
            assertFalse(reopened.state.value is WearRunUiState.Ready)
            assertEquals(1, device.prepared)
        }

    @Test
    fun `휴대폰과 함께 종료한 뒤 새 준비를 받으면 새 시작 화면으로 전환된다`() =
        runTest {
            val device = device()
            val controller = controller(device)
            controller.enterPhoneWatch()
            controller.leavePhoneWatch()
            val fresh = envelope(runId = Id(UUID.randomUUID()))
            assertTrue(WatchPrepReceiver(prepStore, clock).receive(fresh) is DomainResult.Success)
            controller.refresh()
            runCurrent()
            assertEquals(fresh, (controller.state.value as WearRunUiState.Ready).prep)
            val ready = controller.state.value
            controller.leavePhoneWatch()
            assertEquals(ready, controller.state.value)
        }

    @Test
    fun `휴대폰과 함께 종료 정리가 잘못 호출돼도 워치 단독 기록 화면을 유지한다`() =
        runTest {
            prepStore.saved = envelope()
            val controller = controller(device().apply { gps.value = WearGpsState.READY })
            controller.refresh()
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)
            val running = controller.state.value

            controller.leavePhoneWatch()

            assertEquals(running, controller.state.value)
            assertTrue(controller.isRunning)
            controller.pause()
            val paused = controller.state.value
            controller.leavePhoneWatch()
            assertEquals(paused, controller.state.value)
            assertTrue(controller.isRunning)
            controller.finish()
        }

    @Test
    fun `준비 삭제가 실패하면 휴대폰과 함께 모드로 전환하지 않는다`() =
        runTest {
            val prep = envelope()
            prepStore.saved = prep
            val controller = controller(device())
            controller.refresh()
            runCurrent()
            prepStore.failClear = true
            assertTrue(controller.enterPhoneWatch() is DomainResult.Failure)
            assertEquals(prep, prepStore.saved)
            assertTrue(controller.state.value is WearRunUiState.Ready)
        }

    @Test
    fun `워치 단독 기록 중 휴대폰과 함께 시작을 받아도 진행 중 기록을 건드리지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val controller = controller(device().apply { gps.value = WearGpsState.READY })
            controller.refresh()
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)
            assertTrue(controller.enterPhoneWatch() is DomainResult.Failure)
            assertTrue(controller.isRunning)
            assertTrue(controller.state.value is WearRunUiState.Running)
            assertNotNull(prepStore.saved)
            controller.finish()
        }

    private class FakePrepStore : WatchPrepStore {
        var saved: WatchPrepEnvelope? = null
        var failClear = false

        override suspend fun read(): DomainResult<WatchPrepEnvelope?> = DomainResult.Success(saved)

        override suspend fun write(envelope: WatchPrepEnvelope): DomainResult<Unit> {
            saved = envelope
            return DomainResult.Success(Unit)
        }

        override suspend fun clear(): DomainResult<Unit> {
            if (failClear) {
                return DomainResult.Failure(
                    com.learnrun.core.domain.common.DomainError
                        .Unavailable(),
                )
            }
            saved = null
            return DomainResult.Success(Unit)
        }
    }

    private class FakeDevice(
        private val nanos: () -> Long,
    ) : WearRunDevice {
        val gps = MutableStateFlow(WearGpsState.SEARCHING)
        var locationGranted = true
        var locationEnabled = true
        var prepared = 0
        var ended = 0
        var failPrepare = false
        var failGpsService = false
        var prepareWait: CompletableDeferred<Unit>? = null
        var started = 0
        var failStart = false
        var failKeepAlive = false
        var startWait: CompletableDeferred<Unit>? = null
        val keepAlive = mutableListOf<Boolean>()
        val locating = mutableListOf<Boolean>()
        val haptics = mutableListOf<WearHaptic>()

        override val gpsState: StateFlow<WearGpsState> get() = gps

        override fun locations(): Flow<LocationFix> = MutableSharedFlow()

        override fun speeds(): Flow<Pair<Long, Double>> = MutableSharedFlow()

        override fun samples(): Flow<WearSensorSample> = MutableSharedFlow()

        override fun hasLocationPermission(): Boolean = locationGranted

        override fun isLocationEnabled(): Boolean = locationEnabled

        override suspend fun prepare() {
            prepared++
            prepareWait?.await()
            if (failPrepare) error("prepare failed")
        }

        override suspend fun start() {
            startWait?.await()
            if (failStart) error("sensor start rejected")
            started++
        }

        override suspend fun pause() = Unit

        override suspend fun resume() = Unit

        override suspend fun end() {
            ended++
        }

        override fun elapsedRealtimeNanos(): Long = nanos()

        override fun vibrate(haptic: WearHaptic) {
            haptics += haptic
        }

        override suspend fun keepAlive(on: Boolean) {
            if (on && failKeepAlive) error("run service promotion failed")
            keepAlive += on
        }

        override suspend fun keepLocating(on: Boolean) {
            if (on && failGpsService) error("service promotion failed")
            locating += on
        }

        var visible = true

        override fun isScreenVisible(): Boolean = visible
    }

    // S15P31E104-598: 휴대폰이 워치 연결을 끊으면 보관한 준비값과 준비 화면을 지운다(QA 5차 F62).
    @Test
    fun `휴대폰이 준비를 취소하면 준비값과 준비 화면을 지우고 대기 화면으로 돌아간다`() =
        runTest {
            prepStore.saved = envelope()
            val controller = controller(device())
            controller.refresh()
            runCurrent()
            assertTrue(controller.state.value is WearRunUiState.Ready)

            controller.cancelPrep(null)
            runCurrent()

            assertNull(prepStore.saved)
            assertTrue(controller.state.value is WearRunUiState.NoPrep)
        }

    @Test
    fun `다른 기록의 준비 취소는 지금 준비를 지우지 않는다`() =
        runTest {
            prepStore.saved = envelope()
            val controller = controller(device())
            controller.refresh()
            runCurrent()

            controller.cancelPrep(Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000598")))
            runCurrent()

            assertTrue(prepStore.saved != null)
            assertTrue(controller.state.value is WearRunUiState.Ready)
        }

    @Test
    fun `달리는 중에는 준비 취소를 무시한다`() =
        runTest {
            prepStore.saved = envelope()
            val device = device()
            val controller = controller(device)
            controller.refresh()
            runCurrent()
            device.gps.value = WearGpsState.READY
            runCurrent()
            assertTrue(controller.start() is DomainResult.Success)

            controller.cancelPrep(null)

            assertTrue(controller.isRunning)
            assertTrue(prepStore.saved != null)
            controller.finish()
        }
}
