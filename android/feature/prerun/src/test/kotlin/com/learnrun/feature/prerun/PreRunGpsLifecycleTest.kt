package com.learnrun.feature.prerun

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.PreRunGpsMonitor
import com.learnrun.core.domain.prerun.PreRunGpsReading
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.StartRun
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onSubscription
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** 화면 STARTED 수명과 006 등록 성공 대기를 연결해 준비 GPS가 먼저 끊기지 않는지 확인한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class PreRunGpsLifecycleTest {
    private val ids = SeededIdGenerator(5042)
    private val userId = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, userId)
    private val profile = bundle.profile.copy(defaultPhonePosition = PhonePosition.HAND)
    private val readings = MutableSharedFlow<PreRunGpsReading>(extraBufferCapacity = 8)
    private val observedModes = mutableListOf<RunMode>()
    private val monitor =
        object : PreRunGpsMonitor {
            override fun observe(mode: RunMode): Flow<PreRunGpsReading> {
                observedModes += mode
                return if (mode == RunMode.WATCH) {
                    flowOf(PreRunGpsReading(GpsStatus.NOT_USED))
                } else {
                    readings.onSubscription { emit(PreRunGpsReading(GpsStatus.SEARCHING)) }
                }
            }
        }
    private val drafts = Drafts()
    private val controller = FakeRunSessionController(ids)

    @BeforeEach fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        consumer: RunSessionController = controller,
        owner: UserProfile = profile,
        watch: WatchStatus = WatchStatus.NOT_PAIRED,
    ): PreRunViewModel {
        val plans =
            object : TodayRunPlanReader {
                override fun observe() = flowOf(PreRunPlans.ready(bundle))
            }
        return PreRunViewModel(
            PreRunRoute.stage(),
            ObservePreRunState(plans, profiles = flowOf(owner), watchStatuses = flowOf(watch)),
            PreRunDraftSession(userId, PreRunRoute.stage(), drafts, clock, ids),
            StartRun(consumer, drafts),
            flowOf(owner),
            gpsMonitor = monitor,
        )
    }

    @Test
    fun `위치 선택과 GPS가 모두 준비돼야 시작하고 워치에서 휴대폰으로 돌아오면 다시 탐색한다`() =
        runTest {
            val vm = viewModel(owner = profile.copy(defaultPhonePosition = null), watch = WatchStatus.CONNECTED)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.collectGps() }
            vm.onPain(false)
            vm.onFatigue(2)
            vm.confirmCheckIn()
            runCurrent()
            readings.emit(PreRunGpsReading(GpsStatus.READY))
            runCurrent()
            assertEquals(PreRunPrimaryAction.Start(false), vm.state.value!!.primaryAction)

            vm.onPhonePosition(PhonePosition.HAND)
            runCurrent()
            assertEquals(PreRunPrimaryAction.Start(true), vm.state.value!!.primaryAction)

            vm.onRunMode(RunMode.WATCH)
            runCurrent()
            assertEquals(GpsStatus.NOT_USED, vm.state.value!!.gps)
            assertEquals(0, readings.subscriptionCount.value)
            assertTrue(vm.state.value!!.primaryAction is PreRunPrimaryAction.SendToWatch)

            vm.onRunMode(RunMode.PHONE_WATCH)
            runCurrent()
            assertEquals(GpsStatus.SEARCHING, vm.state.value!!.gps)
            assertEquals(PreRunPrimaryAction.Start(false), vm.state.value!!.primaryAction)
            assertEquals(1, readings.subscriptionCount.value)
            readings.emit(PreRunGpsReading(GpsStatus.READY))
            runCurrent()
            assertEquals(PreRunPrimaryAction.Start(true), vm.state.value!!.primaryAction)
            assertEquals(listOf(RunMode.PHONE, RunMode.WATCH, RunMode.PHONE_WATCH), observedModes)
        }

    @Test
    fun `워치 미페어링이면 저장 기본값이 WATCH여도 실제 PHONE 방식으로 GPS를 감시한다`() =
        runTest {
            val vm = viewModel(owner = profile.copy(defaultRunMode = RunMode.WATCH))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.collectGps() }
            runCurrent()
            val summary = requireNotNull(vm.state.value?.runModeSummary)
            assertEquals(RunMode.PHONE, summary.mode)
            assertEquals(listOf(RunMode.PHONE), observedModes)
            assertEquals(GpsStatus.SEARCHING, vm.state.value!!.gps)
            assertEquals(1, readings.subscriptionCount.value)
        }

    @Test
    fun `STARTED에서 구독하고 STOP에서 해제하며 재진입 때 GPS 안내를 반복하지 않는다`() =
        runTest {
            val owner = Owner()
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.collectGps() }
            }
            runCurrent()
            assertEquals(0, readings.subscriptionCount.value)
            owner.registry.currentState = Lifecycle.State.STARTED
            runCurrent()
            assertEquals(1, readings.subscriptionCount.value)
            readings.emit(PreRunGpsReading(GpsStatus.READY))
            runCurrent()
            assertTrue(vm.gpsJumpNotice.value)
            val shownAt = drafts.value!!.gpsJumpNoticeShownAt
            assertNotNull(shownAt)
            owner.registry.currentState = Lifecycle.State.CREATED
            runCurrent()
            assertEquals(0, readings.subscriptionCount.value)
            assertFalse(vm.gpsJumpNotice.value)
            owner.registry.currentState = Lifecycle.State.STARTED
            runCurrent()
            assertEquals(GpsStatus.SEARCHING, vm.state.value!!.gps)
            readings.emit(PreRunGpsReading(GpsStatus.READY))
            runCurrent()
            assertFalse(vm.gpsJumpNotice.value)
            assertEquals(shownAt, drafts.value!!.gpsJumpNoticeShownAt)
            owner.registry.currentState = Lifecycle.State.DESTROYED
        }

    @Test
    fun `READY가 이어지는 동안 안내 저장은 한 번만 시도하고 실패해도 시작 오류로 올리지 않는다`() =
        runTest {
            val vm = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.collectGps() }
            runCurrent()
            drafts.failNoticeSave = true

            // fix마다 lastFix가 바뀌어 reading도 매초 새 값이다.
            repeat(3) { readings.emit(PreRunGpsReading(GpsStatus.READY, FakeLocationUpdates.fix(5.0, it.toLong()))) }
            runCurrent()

            assertEquals(1, drafts.noticeSaves)
            assertFalse(vm.gpsJumpNotice.value)
            assertEquals(null, vm.state.value!!.error)

            // 다시 잡히면 그때 한 번 더 시도한다.
            drafts.failNoticeSave = false
            readings.emit(PreRunGpsReading(GpsStatus.SEARCHING))
            readings.emit(PreRunGpsReading(GpsStatus.READY, FakeLocationUpdates.fix(5.0, 9)))
            runCurrent()

            assertEquals(2, drafts.noticeSaves)
            assertTrue(vm.gpsJumpNotice.value)
        }

    @Test
    fun `006이 등록 성공을 확인할 때까지 준비 GPS를 유지하고 성공 후 해제한다`() =
        runTest {
            val registered = CompletableDeferred<Unit>()
            val requested = CompletableDeferred<Unit>()
            val consumer =
                object : RunSessionController by controller {
                    override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
                        requested.complete(Unit)
                        registered.await()
                        return controller.start(request)
                    }
                }
            val vm = viewModel(consumer)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.collectGps() }
            vm.onPain(false)
            vm.onFatigue(2)
            vm.confirmCheckIn()
            runCurrent()
            readings.emit(PreRunGpsReading(GpsStatus.READY))
            runCurrent()
            vm.start()
            runCurrent()
            assertTrue(requested.isCompleted)
            assertEquals(1, readings.subscriptionCount.value)
            registered.complete(Unit)
            runCurrent()
            assertEquals(0, readings.subscriptionCount.value)
            assertEquals(1, controller.startRequests.size)
        }

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private class Drafts : PreRunDraftRepository {
        var value: PreRunDraft? = null
        var failNoticeSave = false
        var noticeSaves = 0

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            if (draft.gpsJumpNoticeShownAt != null && value?.gpsJumpNoticeShownAt == null) {
                noticeSaves += 1
                if (failNoticeSave) return DomainResult.Failure(DomainError.Unavailable())
            }
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
