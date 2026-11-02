package com.learnrun.feature.prerun

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.fixtures.watch.FakeWatchPrepSender
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.SendToWatch
import com.learnrun.feature.prerun.usecase.StartRun
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** 실제 005 ViewModel·요청 팩토리·StartRun을 fake 006까지 연결한다. GPS READY는 테스트에서만 주입한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class PreRunStartFlowTest {
    private val ids = SeededIdGenerator(5027)
    private val owner = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val profile = bundle.profile.copy(defaultPhonePosition = PhonePosition.HAND)
    private var plan = PreRunPlans.ready(bundle)
    private var reads = 0
    private val reader =
        object : TodayRunPlanReader {
            override fun observe() =
                flow {
                    reads++
                    emit(plan)
                }
        }
    private val repository = Drafts()
    private val controller = FakeRunSessionController(ids)
    private val gps = MutableStateFlow(GpsStatus.READY)
    private val navigation = Channel<OpenPreRunSession>(Channel.BUFFERED)

    @BeforeEach fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        position: PhonePosition? = profile.defaultPhonePosition,
        locations: com.learnrun.core.domain.tracking.LocationUpdates? = null,
        mode: RunMode = RunMode.PHONE,
        watchStatus: WatchStatus = WatchStatus.NOT_PAIRED,
        startController: RunSessionController = controller,
        gpsFlow: Flow<GpsStatus> = gps,
        weatherFlow: Flow<WindForecast> = flowOf(WindForecast.Loading),
        onMetric: (PreRunMetric) -> Unit = {},
        nowMs: () -> Long = { 0L },
        watchSender: SendToWatch? = null,
        // 정리가 실제로 도는지 보려면 테스트 scheduler에 묶인 scope를 넘긴다.
        cleanup: kotlinx.coroutines.CoroutineScope? = null,
    ) = PreRunViewModel(
        PreRunRoute.stage(),
        ObservePreRunState(
            reader,
            profiles = flowOf(profile.copy(defaultPhonePosition = position, defaultRunMode = mode)),
            locations = locations,
            watchStatuses = flowOf(watchStatus),
        ),
        PreRunDraftSession(owner, PreRunRoute.stage(), repository, clock, ids),
        StartRun(startController, repository),
        flowOf(profile.copy(defaultPhonePosition = position, defaultRunMode = mode)),
        gpsFlow,
        weatherFlow,
        onOpenRun = { navigation.trySend(it).getOrThrow() },
        onMetric = onMetric,
        elapsedRealtimeMs = nowMs,
        sendToWatch = watchSender,
        cleanupScope = cleanup ?: kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate),
    )

    // 통증·피로도를 고른다. 두 답이 모두 차면 "다음" 없이 체크인을 확인한다.
    private fun PreRunViewModel.checkIn() {
        onPain(false)
        onFatigue(2)
    }

    private fun PreRunViewModel.enabled() = (state.value?.primaryAction as? PreRunPrimaryAction.Start)?.enabled == true

    @Test fun `화면에서 30분 지난 체크인은 초기화하고 다시 답한 뒤 시작할 수 있다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            val oldId = repository.value!!.draftId
            clock.advance(Duration.ofMinutes(31))
            vm.start()
            runCurrent()
            assertTrue(controller.startRequests.isEmpty())
            assertFalse(vm.enabled())
            assertNull(
                vm.state.value!!
                    .checkIn.pain,
            )
            assertNull(
                vm.state.value!!
                    .checkIn.fatigue,
            )
            assertEquals("CHECK_IN_EXPIRED", (vm.state.value!!.error as? DomainError.Validation)?.code)
            assertTrue(oldId != repository.value!!.draftId)
            vm.confirmCheckIn()
            runCurrent()
            assertFalse(vm.enabled())
            vm.checkIn()
            runCurrent()
            assertTrue(vm.enabled())
            vm.start()
            runCurrent()
            assertEquals(1, controller.startRequests.size)
            assertEquals(
                clock.now(),
                controller.startRequests
                    .single()
                    .start.checkIn
                    ?.recordedAt,
            )
        }

    @Test fun `워치 전달도 만료된 답으로 보내지 않고 재체크인 후에만 전송한다`() =
        runTest {
            val sender = FakeWatchPrepSender(clock)
            val stageStore = InMemoryStageRepository(owner, clock, InMemoryRunRepository(owner, clock, ids))
            val stages =
                object : StageRepository by stageStore {
                    override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> =
                        DomainResult.Success(
                            TrackingStarts.maintenance25Min(startedAt = clock.now()).startSnapshot!!.copy(runId = request.runId!!),
                        )
                }
            val send = SendToWatch(stages, sender, repository, InMemoryProfileRepository(owner, clock, ids), ids)
            val vm = viewModel(mode = RunMode.WATCH, watchStatus = WatchStatus.CONNECTED, watchSender = send)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            clock.advance(Duration.ofMinutes(31))
            vm.start()
            runCurrent()
            assertTrue(sender.calls.isEmpty())
            assertFalse((vm.state.value!!.primaryAction as PreRunPrimaryAction.SendToWatch).enabled)
            assertEquals("CHECK_IN_EXPIRED", (vm.state.value!!.error as? DomainError.Validation)?.code)
            vm.checkIn()
            runCurrent()
            vm.start()
            runCurrent()
            assertEquals(1, sender.calls.size)
            assertTrue(vm.watchSent.value)
        }

    private fun delayedController(
        gate: CompletableDeferred<Unit>,
        failure: DomainError? = null,
        cancelStart: Boolean = false,
    ): RunSessionController =
        object : RunSessionController by controller {
            override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
                gate.await()
                if (cancelStart) throw CancellationException("테스트 시작 취소")
                return failure?.let { DomainResult.Failure(it) } ?: controller.start(request)
            }
        }

    @Test
    fun `날씨와 GPS가 응답하지 않아도 저장된 계획과 체크인 화면을 먼저 제공한다`() =
        runTest {
            val vm = viewModel(gpsFlow = flow { awaitCancellation() }, weatherFlow = flow { awaitCancellation() })
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            runCurrent()
            val first = requireNotNull(vm.state.value)
            assertEquals(plan, first.todayPlan)
            assertEquals(GpsStatus.SEARCHING, first.gps)
            assertEquals(WindForecast.Loading, first.weather)
            assertFalse(vm.enabled())
            vm.checkIn()
            runCurrent()
            assertTrue(requireNotNull(vm.state.value).checkIn.complete)
            assertFalse(vm.enabled())
        }

    @Test
    fun `선택 시간은 GPS 전에 기록하고 성공 이벤트는 재출발해도 한번만 남긴다`() =
        runTest {
            var now = 0L
            val events = mutableListOf<PreRunMetric>()
            gps.value = GpsStatus.SEARCHING
            val vm = viewModel(onMetric = events::add, nowMs = { now })
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            runCurrent()
            now = 3_000
            vm.checkIn()
            runCurrent()
            assertEquals(listOf(PreRunMetric.SelectionReady(3_000)), events)
            now = 63_000
            gps.value = GpsStatus.READY
            runCurrent()
            vm.start()
            runCurrent()
            vm.start()
            runCurrent()
            assertEquals(listOf(PreRunMetric.SelectionReady(3_000), PreRunMetric.Started(true, true)), events)
        }

    @Test
    fun `휴대폰과 워치 시작 응답 대기는 성공 뒤 해제되고 중복 출발은 계속 막는다`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val vm = viewModel(mode = RunMode.PHONE_WATCH, watchStatus = WatchStatus.CONNECTED, startController = delayedController(gate))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            assertFalse(vm.state.value!!.waitingForWatchStart)
            vm.start()
            runCurrent()
            assertEquals(
                RunMode.PHONE_WATCH,
                vm.state.value
                    ?.runModeSummary
                    ?.mode,
            )
            assertTrue(vm.state.value!!.waitingForWatchStart)
            assertFalse(vm.enabled())
            gate.complete(Unit)
            runCurrent()
            assertFalse(vm.state.value!!.waitingForWatchStart)
            assertFalse(vm.enabled())
            assertEquals(1, controller.startRequests.size)
        }

    @Test
    fun `휴대폰과 워치 시작 실패나 취소 뒤에는 대기를 해제하고 재시도를 허용한다`() =
        runTest {
            for (cancelStart in listOf(false, true)) {
                val gate = CompletableDeferred<Unit>()
                val vm =
                    viewModel(
                        mode = RunMode.PHONE_WATCH,
                        watchStatus = WatchStatus.CONNECTED,
                        startController = delayedController(gate, DomainError.Offline, cancelStart),
                    )
                val collection = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
                vm.checkIn()
                runCurrent()
                vm.start()
                runCurrent()
                assertTrue(vm.state.value!!.waitingForWatchStart)
                gate.complete(Unit)
                runCurrent()
                assertFalse(vm.state.value!!.waitingForWatchStart)
                assertTrue(vm.enabled())
                if (!cancelStart) assertEquals(DomainError.Offline, vm.state.value?.error)
                collection.cancel()
            }
        }

    @Test
    fun `휴대폰 시작과 연결되지 않아 PHONE으로 바뀐 시작에는 워치 대기가 없다`() =
        runTest {
            for (mode in listOf(RunMode.PHONE, RunMode.PHONE_WATCH)) {
                val gate = CompletableDeferred<Unit>()
                val vm = viewModel(mode = mode, startController = delayedController(gate, DomainError.Offline))
                val collection = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
                vm.checkIn()
                runCurrent()
                vm.start()
                runCurrent()
                assertEquals(
                    RunMode.PHONE,
                    vm.state.value
                        ?.runModeSummary
                        ?.mode,
                )
                assertFalse(vm.state.value!!.waitingForWatchStart)
                assertFalse(vm.enabled())
                gate.complete(Unit)
                runCurrent()
                assertFalse(vm.state.value!!.waitingForWatchStart)
                collection.cancel()
            }
        }

    @Test
    fun `두 휴대폰 방식의 버튼은 READY 외 모든 GPS 상태에서 비활성이다`() =
        runTest {
            for (mode in listOf(RunMode.PHONE, RunMode.PHONE_WATCH)) {
                val vm = viewModel(mode = mode)
                val collection = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
                vm.checkIn()
                for (status in GpsStatus.entries.filter { it != GpsStatus.READY }) {
                    gps.value = status
                    runCurrent()
                    assertFalse(vm.enabled(), "$mode / $status")
                    vm.start()
                }
                gps.value = GpsStatus.READY
                runCurrent()
                assertTrue(vm.enabled(), "$mode / READY")
                assertTrue(controller.startRequests.isEmpty())
                collection.cancel()
            }
        }

    @Test
    fun `위치 서비스 OFF는 주입된 READY보다 우선하여 시작을 막는다`() =
        runTest {
            val locations =
                com.learnrun.core.fixtures.prerun
                    .FakeLocationUpdates(com.learnrun.core.domain.tracking.LocationAvailability.OFF)
            val vm = viewModel(locations = locations)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            assertEquals(GpsStatus.LOCATION_OFF, vm.state.value?.gps)
            assertFalse(vm.enabled())
            vm.start()
            runCurrent()
            assertTrue(controller.startRequests.isEmpty())
        }

    @Test
    fun `GPS가 준비돼도 PHONE 위치가 없으면 시작 버튼과 명령을 막는다`() =
        runTest {
            val vm = viewModel(position = null)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            assertFalse(vm.enabled())
            vm.start()
            runCurrent()
            assertTrue(controller.startRequests.isEmpty())
            assertNotNull(repository.value)
        }

    @Test
    fun `체크인과 GPS가 준비되기 전에는 요청하지 않고 성공은 한 번만 전달하고 초안을 지운다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            runCurrent()
            vm.start()
            assertEquals(0, controller.startRequests.size)
            vm.checkIn()
            gps.value = GpsStatus.SEARCHING
            runCurrent()
            assertFalse(vm.enabled())
            vm.start()
            assertEquals(0, controller.startRequests.size)
            gps.value = GpsStatus.READY
            runCurrent()
            assertTrue(vm.enabled())
            navigation.receiveAsFlow().test {
                vm.start()
                vm.start()
                runCurrent()
                assertNull(awaitItem().cleanupError)
                expectNoEvents()
            }
            assertEquals(1, controller.startRequests.size)
            assertEquals(
                2,
                controller.startRequests
                    .single()
                    .start.checkIn
                    ?.fatigue,
            )
            assertNull(repository.value)
            assertFalse(vm.enabled())
        }

    @Test
    fun `계획 오류마다 다시 관찰하고 초안을 유지하며 최신 버전으로 재시도한다`() =
        runTest {
            for (code in listOf("SELECTION_STALE", "CHALLENGE_UNAVAILABLE", "STAGE_NOT_READY")) {
                val vm = viewModel()
                val collection = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
                vm.checkIn()
                runCurrent()
                val draftId = repository.value?.draftId
                val before = reads
                plan = plan.copy(version = plan.version + 1)
                controller.enqueueStartResult(DomainResult.Failure(DomainError.Validation(code)))
                vm.start()
                runCurrent()
                assertEquals(draftId, repository.value?.draftId)
                assertTrue(reads > before)
                assertEquals(
                    plan.version,
                    vm.state.value
                        ?.todayPlan
                        ?.version,
                )
                assertEquals(DomainError.Validation(code), vm.state.value?.error)
                assertTrue(vm.enabled())
                collection.cancel()
            }
        }

    @Test
    fun `정책 미등록과 서비스 실패는 초안을 보존하고 재시도를 허용한다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            for (error in listOf(
                DomainError.Validation("NOT_ALLOWED", "policy"),
                DomainError.Validation("FOREGROUND_START_FAILED", "foregroundService"),
            )) {
                controller.enqueueStartResult(DomainResult.Failure(error))
                vm.start()
                runCurrent()
                assertEquals(error, vm.state.value?.error)
                assertNotNull(repository.value)
                assertTrue(vm.enabled())
            }
            navigation.receiveAsFlow().test {
                vm.start()
                runCurrent()
                awaitItem()
            }
            assertNull(repository.value)
            assertEquals(3, controller.startRequests.size)
        }

    @Test
    fun `진행 중 run 오류는 초안을 지우지 않고 달리기 화면으로 보낸다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            controller.enqueueStartResult(DomainResult.Failure(DomainError.Validation("NOT_ALLOWED", "runSession")))
            navigation.receiveAsFlow().test {
                vm.start()
                runCurrent()
                awaitItem()
            }
            assertNotNull(repository.value)
            assertFalse(vm.enabled())
        }

    @Test
    fun `성공 뒤 초안 삭제 실패도 다시 시작하지 않고 성공 화면으로 보낸다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            repository.cleanupError = DomainError.Unavailable()
            navigation.receiveAsFlow().test {
                vm.start()
                runCurrent()
                assertEquals(repository.cleanupError, awaitItem().cleanupError)
            }
            vm.start()
            runCurrent()
            assertEquals(1, controller.startRequests.size)
            assertNotNull(repository.value)
        }

    @Test
    fun `두 답을 모두 고르면 다음을 누르지 않아도 시작할 수 있고 한쪽만 고르면 막는다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            runCurrent()
            val advance = vm.checkInAdvance.value
            vm.onPain(false)
            runCurrent()
            assertFalse(vm.enabled())
            assertNull(repository.value?.checkInCompletedAt)
            assertEquals(advance, vm.checkInAdvance.value)

            vm.onFatigue(2)
            runCurrent()
            assertNotNull(repository.value?.checkInCompletedAt)
            assertTrue(vm.enabled())
            assertFalse(vm.painNotice.value)
            assertEquals(advance + 1, vm.checkInAdvance.value)
            vm.start()
            runCurrent()
            assertEquals(1, controller.startRequests.size)
        }

    @Test
    fun `통증이 있으면 두 답을 고를 때 안내를 띄우고 닫기 전에는 시작할 수 없다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.onPain(true)
            runCurrent()
            assertFalse(vm.painNotice.value)
            assertFalse(vm.enabled())

            vm.onFatigue(3)
            runCurrent()
            assertTrue(vm.painNotice.value)
            assertNotNull(repository.value?.painNoticeShownAt)
            assertFalse(vm.enabled())
            vm.start()
            runCurrent()
            assertTrue(controller.startRequests.isEmpty())
            // 안내가 떠 있는 동안 "다음"을 눌러도 안내를 건너뛰지 않는다.
            vm.confirmCheckIn()
            runCurrent()
            assertTrue(vm.painNotice.value)
            assertFalse(vm.enabled())

            val advance = vm.checkInAdvance.value
            vm.dismissPainNotice()
            runCurrent()
            assertTrue(vm.enabled())
            // 자동 확인으로 뜬 안내는 닫아도 체크인 카드에 머물러 통증 부위를 고를 수 있다.
            assertEquals(advance, vm.checkInAdvance.value)
            vm.onPainArea(com.learnrun.core.domain.prerun.PainArea.KNEE)
            runCurrent()
            assertFalse(vm.painNotice.value)
            assertTrue(vm.enabled())
            vm.confirmCheckIn()
            runCurrent()
            assertEquals(advance + 1, vm.checkInAdvance.value)
        }

    @Test
    fun `확인한 뒤 답을 고치면 자동으로 다시 확인하고 안내는 다시 띄우지 않는다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.onPain(true)
            vm.onFatigue(3)
            runCurrent()
            vm.dismissPainNotice()
            runCurrent()
            assertTrue(vm.enabled())
            val first = repository.value?.checkInCompletedAt
            val advance = vm.checkInAdvance.value

            clock.advance(Duration.ofMinutes(1))
            vm.onFatigue(4)
            vm.onPainArea(com.learnrun.core.domain.prerun.PainArea.KNEE)
            runCurrent()
            assertFalse(vm.painNotice.value)
            assertTrue(vm.enabled())
            assertEquals(4, repository.value?.fatigue)
            assertEquals(clock.now(), repository.value?.checkInCompletedAt)
            assertTrue(first != repository.value?.checkInCompletedAt)
            // 같은 초안에서 답을 고칠 때는 화면을 다시 넘기지 않는다.
            assertEquals(advance, vm.checkInAdvance.value)
        }

    @Test
    fun `워치로 보낸 뒤에도 뒤로 가기와 홈으로는 바로 화면을 나간다`() =
        runTest {
            val sender = FakeWatchPrepSender(clock)
            val stageStore = InMemoryStageRepository(owner, clock, InMemoryRunRepository(owner, clock, ids))
            val stages =
                object : StageRepository by stageStore {
                    override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> =
                        DomainResult.Success(
                            TrackingStarts.maintenance25Min(startedAt = clock.now()).startSnapshot!!.copy(runId = request.runId!!),
                        )
                }
            val send = SendToWatch(stages, sender, repository, InMemoryProfileRepository(owner, clock, ids), ids)
            val vm = viewModel(mode = RunMode.WATCH, watchStatus = WatchStatus.CONNECTED, watchSender = send)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            vm.start()
            runCurrent()
            assertTrue(vm.watchSent.value)
            assertFalse((vm.state.value!!.primaryAction as PreRunPrimaryAction.SendToWatch).enabled)
            // 같은 준비를 다시 보내지 않는다.
            vm.start()
            runCurrent()
            assertEquals(1, sender.calls.size)

            repository.exitError = DomainError.Unavailable()
            var left = 0
            vm.leave { left++ }
            assertEquals(1, left)
            // 헤더 뒤로·시스템 뒤로·"홈으로"가 겹쳐도 한 번만 나간다.
            vm.leave { left++ }
            runCurrent()
            assertEquals(1, left)
        }

    private fun watchSender(
        sender: com.learnrun.core.domain.watch.WatchPrepSender,
        profiles: InMemoryProfileRepository = InMemoryProfileRepository(owner, clock, ids),
    ): SendToWatch {
        val stageStore = InMemoryStageRepository(owner, clock, InMemoryRunRepository(owner, clock, ids))
        val stages =
            object : StageRepository by stageStore {
                override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> =
                    DomainResult.Success(
                        TrackingStarts.maintenance25Min(startedAt = clock.now()).startSnapshot!!.copy(runId = request.runId!!),
                    )
            }
        return SendToWatch(stages, sender, repository, profiles, ids)
    }

    // 회귀(S15P31E104-382): origin/dev의 leave는 초안 정리가 끝난 뒤에야 onLeft를 불러, 정리가 멈추면 뒤로 가기가 먹지 않았다.
    @Test
    fun `워치로 보낸 뒤 초안 정리가 끝나지 않아도 뒤로 가기는 바로 나간다`() =
        runTest {
            val vm =
                viewModel(mode = RunMode.WATCH, watchStatus = WatchStatus.CONNECTED, watchSender = watchSender(FakeWatchPrepSender(clock)))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            vm.start()
            runCurrent()
            assertTrue(vm.watchSent.value)
            repository.exitHangs = true
            var left = 0
            vm.leave { left++ }
            runCurrent()
            assertEquals(1, left)
        }

    @Test
    fun `워치 화면이 아니어도 초안 정리가 끝나지 않으면 뒤로 가기는 바로 나간다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            runCurrent()
            repository.exitHangs = true
            var left = 0
            vm.leave { left++ }
            runCurrent()
            assertEquals(1, left)
        }

    // 회귀: origin/dev의 leave는 전달·시작 중(starting)이면 아무 일 없이 돌아갔다.
    // 워치가 이미 준비를 받았을 수 있어 전달은 취소하지 않고 끝까지 둔 뒤 초안 정리를 이어서 돌린다.
    @Test
    fun `워치 전달이 끝나지 않아도 뒤로 가기는 바로 나가고 전달은 끝까지 마친 뒤 정리한다`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val waiting =
                object : com.learnrun.core.domain.watch.WatchPrepSender {
                    var calls = 0
                    var finished = 0

                    override suspend fun send(
                        request: RunStartRequest,
                        snapshot: RunStartSnapshot,
                    ): DomainResult<Unit> {
                        calls++
                        gate.await()
                        finished++
                        return DomainResult.Success(Unit)
                    }
                }
            val profiles = InMemoryProfileRepository(owner, clock, ids)
            val vm =
                viewModel(
                    mode = RunMode.WATCH,
                    watchStatus = WatchStatus.CONNECTED,
                    watchSender = watchSender(waiting, profiles),
                    cleanup = backgroundScope,
                )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            vm.start()
            runCurrent()
            assertEquals(1, waiting.calls)
            var left = 0
            vm.leave { left++ }
            assertEquals(1, left)
            runCurrent()
            // 정리는 전달이 끝날 때까지 기다린다.
            assertEquals(0, repository.exitCalls)
            assertNotNull(repository.value)

            gate.complete(Unit)
            runCurrent()
            assertEquals(1, waiting.finished)
            assertTrue(vm.watchSent.value)
            assertNull(repository.value)
            assertEquals(RunMode.WATCH, profiles.observe().first().defaultRunMode)
            assertEquals(1, repository.exitCalls)
        }

    @Test
    fun `나가면 초안 정리가 실제로 돌고 두 번 나가도 한 번만 정리한다`() =
        runTest {
            val vm = viewModel(cleanup = backgroundScope)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.onPain(false)
            runCurrent()
            assertNotNull(repository.value)
            var left = 0
            vm.leave { left++ }
            vm.leave { left++ }
            runCurrent()
            assertEquals(1, left)
            assertEquals(1, repository.exitCalls)
            assertNull(repository.value)
        }

    @Test
    fun `휴대폰 시작 중에는 뒤로 가기로 시작을 취소하지 않고 시작이 끝나면 달리기 화면으로 간다`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val vm = viewModel(startController = delayedController(gate))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            vm.checkIn()
            runCurrent()
            vm.start()
            runCurrent()
            var left = 0
            vm.leave { left++ }
            runCurrent()
            // 006이 run을 저장한 뒤 취소되면 활성 run이 남으므로 시작 중에는 나가지 않는다.
            assertEquals(0, left)
            assertTrue(navigation.tryReceive().isFailure)
            gate.complete(Unit)
            runCurrent()
            assertEquals(1, controller.startRequests.size)
            assertNotNull(navigation.tryReceive().getOrNull())
            assertEquals(0, left)
        }

    @Test
    fun `초안 정리에 실패해도 뒤로 가기는 화면을 나간다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            runCurrent()
            repository.exitError = DomainError.Unavailable()
            var left = 0
            vm.leave { left++ }
            runCurrent()
            assertEquals(1, left)
        }

    private class Drafts : PreRunDraftRepository {
        var value: PreRunDraft? = null
        var cleanupError: DomainError? = null

        override suspend fun get() = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        var exitError: DomainError? = null

        // 기기에서 정리가 끝나지 않던 상황을 흉내 낸다. 설정하면 화면 이탈 정리가 영영 끝나지 않는다.
        var exitHangs = false

        var exitCalls = 0

        // 실제 저장소처럼 체크인을 마치지 않은 초안만 지운다.
        override suspend fun discardOnExit(): DomainResult<Unit> {
            exitCalls++
            if (exitHangs) awaitCancellation()
            exitError?.let { return DomainResult.Failure(it) }
            if (value?.checkInCompletedAt == null) value = null
            return DomainResult.Success(Unit)
        }

        override suspend fun complete(): DomainResult<Unit> {
            cleanupError?.let { return DomainResult.Failure(it) }
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
