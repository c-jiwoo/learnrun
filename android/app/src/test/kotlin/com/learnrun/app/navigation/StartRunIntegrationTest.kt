package com.learnrun.app.navigation

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.learnrun.app.watch.RunControllerHarness
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.onboarding.toEntity
import com.learnrun.core.data.prerun.PreRunDraftRepositoryImpl
import com.learnrun.core.data.prerun.location.GpsFixMonitor
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.stage.StageDataModule
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.feature.prerun.PreRunRoute
import com.learnrun.feature.prerun.PreRunViewModel
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.StartRun
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** 005 → 실제 004·006·Room 경계. OS 위치 등록만 제어하고 준비 GPS 해제 순서를 확인한다. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class StartRunIntegrationTest {
    private lateinit var harness: RunControllerHarness
    private lateinit var drafts: PreRunDraftRepositoryImpl
    private lateinit var vm: PreRunViewModel
    private val source = RegisteredLocations()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val opened = CompletableDeferred<Unit>()

    @Before
    fun setUp() =
        runBlocking {
            Dispatchers.setMain(Dispatchers.Unconfined)
            val context = ApplicationProvider.getApplicationContext<Application>()
            val owner =
                com.learnrun.core.domain.model
                    .Id(UUID.fromString("00500000-0000-4000-8000-000000000062"))
            harness = RunControllerHarness(context, owner, 5062)
            harness.open()
            val clock = harness.clock
            val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
            val db = harness.databases.require()
            db.withTransaction {
                db.userProfileDao().upsert(bundle.profile.copy(defaultPhonePosition = PhonePosition.HAND).toEntity(null, null))
                db.stageDao().upsertMeasurements(bundle.measurements.map { it.toEntity() })
                bundle.stageLadders.forEach {
                    db.stageLadderDao().insert(
                        it
                            .copy(
                                appliedProfileGoal =
                                    AppliedProfileGoal.from(
                                        requireNotNull(bundle.profile.axis),
                                        bundle.profile.goal,
                                        bundle.profile.targetDistanceMeters,
                                    ),
                            ).toEntity(),
                    )
                }
                bundle.weeklyRunGuides.forEach { db.weeklyRunGuideDao().merge(it.toEntity()) }
                db.stageDao().upsertStage(requireNotNull(bundle.stageState).toEntity())
                db.onboardingProgressDao().upsert(
                    OnboardingProgress
                        .start(owner, clock.now())
                        .copy(lastSavedStep = OnboardingStep.COMPLETED, completedAt = clock.now())
                        .toEntity(null),
                )
            }
            val outbox = OutboxWriter(harness.ids)
            val profiles = ProfileRepositoryImpl(harness.databases, outbox, clock, harness.ids)
            drafts = PreRunDraftRepositoryImpl(harness.databases, clock)
            val reader =
                ObserveTodayRunPlan(harness.databases, clock, StageRuleEngineImpl(), outbox, StageDataModule.clockTicker(context, clock))
            val permissions = FakePermissionStateProvider(clock).apply { updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) } }
            vm =
                PreRunViewModel(
                    PreRunRoute.stage(),
                    ObservePreRunState(reader, profiles = profiles.observe()),
                    PreRunDraftSession(owner, PreRunRoute.stage(), drafts, clock, harness.ids),
                    StartRun(harness.controller(locations = source), drafts, profiles),
                    profiles = profiles.observe(),
                    gpsMonitor = GpsFixMonitor(source, permissions, harness.monotonic),
                    onOpenRun = { opened.complete(Unit) },
                )
            scope.launch { vm.state.collect {} }
            scope.launch { vm.collectGps() }
            withTimeout(10_000) { vm.state.first { it?.gps == GpsStatus.READY } }
            vm.onSelectionChange(RunSelection(RunSlotKind.INTERVAL))
            withTimeout(10_000) { vm.state.first { it?.intervalPlan != null } }
            vm.onPain(false)
            withTimeout(10_000) { vm.state.first { it?.checkIn?.pain == false } }
            vm.onFatigue(2)
            withTimeout(10_000) { vm.state.first { it?.checkIn?.fatigue == 2 } }
            vm.confirmCheckIn()
            withTimeout(10_000) { vm.state.first { (it?.primaryAction as? PreRunPrimaryAction.Start)?.enabled == true } }
            Unit
        }

    @After
    fun tearDown() =
        runBlocking {
            if (::vm.isInitialized) vm.viewModelScope.cancel()
            scope.cancel()
            if (::harness.isInitialized) harness.close()
            Dispatchers.resetMain()
        }

    @Test(timeout = 60_000)
    fun `실제 등록 확인까지 준비 GPS를 유지하고 성공 뒤 추적 구독만 남긴다`() =
        runBlocking {
            val expectedPlan = requireNotNull(vm.state.value?.intervalPlan)
            vm.start()
            withTimeout(10_000) { source.trackingRequested.await() }
            assertEquals(2, source.active.value)
            assertFalse(opened.isCompleted)
            assertNotNull(drafts.get().getOrNull())
            source.registration.complete(Unit)
            withTimeout(10_000) { opened.await() }
            val saved = harness.runs.observe(requireNotNull(harness.holder.snapshot.value).runId).first()!!
            withTimeout(10_000) { source.active.first { it == 1 } }
            assertEquals(RunKind.INTERVAL, saved.kind)
            assertEquals(PhonePosition.HAND, saved.phonePosition)
            assertEquals(2, saved.checkIn?.fatigue)
            assertTrue(requireNotNull(saved.tracking.intervals).isNotEmpty())
            assertEquals(expectedPlan.segments.map { it.plannedMs }, saved.tracking.intervals!!.map { it.plannedMs })
            assertEquals(expectedPlan.segments.map { it.targetPace }, saved.tracking.intervals!!.map { it.targetPace })
            assertNotNull(saved.tracking.intervalSummary)
            assertNull(drafts.get().getOrNull())
        }

    @Test(timeout = 60_000)
    fun `실제 등록 실패는 준비 GPS와 초안을 남기고 재시도를 허용한다`() =
        runBlocking {
            source.registrationFailure = true
            vm.start()
            withTimeout(10_000) { source.trackingRequested.await() }
            source.registration.complete(Unit)
            val failed =
                withTimeout(10_000) {
                    vm.state.first { it?.error != null && (it.primaryAction as? PreRunPrimaryAction.Start)?.enabled == true }
                }!!
            assertTrue((failed.primaryAction as PreRunPrimaryAction.Start).enabled)
            assertFalse(opened.isCompleted)
            assertNotNull(drafts.get().getOrNull())
            withTimeout(10_000) { source.active.first { it == 1 } }
            Unit
        }

    private class RegisteredLocations : LocationUpdates {
        val active = MutableStateFlow(0)
        private val subscriptions = AtomicInteger()
        val trackingRequested = CompletableDeferred<Unit>()
        val registration = CompletableDeferred<Unit>()
        var registrationFailure = false

        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
            flow {
                val number = subscriptions.incrementAndGet()
                active.update { it + 1 }
                try {
                    if (number > 1) {
                        trackingRequested.complete(Unit)
                        registration.await()
                        if (registrationFailure) throw SecurityException("test registration failure")
                    }
                    onRegistered()
                    emit(LocationFix(0L, 37.5, 127.0, null, 10.0, null))
                    awaitCancellation()
                } finally {
                    active.update { it - 1 }
                }
            }

        override fun availability() = flowOf(LocationAvailability.AVAILABLE)
    }
}
