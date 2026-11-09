package com.learnrun.feature.records

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import com.learnrun.feature.records.growth.GrowthState
import com.learnrun.feature.records.growth.GrowthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GrowthViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()

    @BeforeEach fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    private fun model(repository: RecordsReadRepository): GrowthViewModel =
        ViewModelProvider(
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            },
            viewModelFactory { initializer { GrowthViewModel(repository) } },
        )[GrowthViewModel::class.java]

    @Test
    fun `AXIS_CHANGED reads applied ladder axis and follows later owner update without reservations`() =
        runTest(dispatcher) {
            val fixture = RecordsScenarios.generate(RecordsScenario.AXIS_CHANGED).foundation
            // Golden 입력은 프로필 DURATION, 적용된 사다리 DISTANCE다. UI는 프로필/준비 port를 갖지 않는다.
            val applied = MutableStateFlow(growthView(fixture.stageState!!.axis))
            val repository = GrowthRepository(applied)
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertEquals(
                Axis.DISTANCE,
                vm.state.value.view!!
                    .axis,
            )
            assertEquals(listOf(null to null), repository.calls)
            applied.value = growthView(fixture.profile.axis!!)
            runCurrent()
            assertEquals(
                Axis.DURATION,
                vm.state.value.view!!
                    .axis,
            )
            assertEquals(listOf(null to null), repository.calls)
        }

    @Test
    fun `axis distance selections persist on updates and reset only when no longer available`() =
        runTest(dispatcher) {
            val applied = MutableStateFlow(growthView(Axis.DISTANCE))
            val repository = GrowthRepository(applied)
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.selectAxis(Axis.RECORD)
            runCurrent()
            vm.selectTargetDistance(3_000.0)
            runCurrent()
            vm.selectAxis(Axis.RECORD)
            runCurrent()
            assertEquals(
                3_000.0,
                vm.state.value.view!!
                    .targetDistanceMeters,
            )
            applied.value = growthView(Axis.DURATION)
            runCurrent()
            assertEquals(
                Axis.RECORD,
                vm.state.value.view!!
                    .axis,
            )
            assertEquals(
                3_000.0,
                vm.state.value.view!!
                    .targetDistanceMeters,
            )
            applied.value = applied.value.copy(availableTargetDistancesMeters = listOf(5_000.0))
            runCurrent()
            assertEquals(Axis.RECORD to null, repository.calls.last())
            applied.value = applied.value.copy(availableAxes = listOf(Axis.DURATION))
            runCurrent()
            assertEquals(
                Axis.DURATION,
                vm.state.value.view!!
                    .axis,
            )
            assertEquals(null to null, repository.calls.last())
            val count = repository.calls.size
            vm.selectAxis(Axis.WEIGHT)
            vm.selectTargetDistance(5_000.0)
            runCurrent()
            assertEquals(count, repository.calls.size)
        }

    @Test
    fun `delayed requery and unavailable selection corrections retain displayed view without loading flashes`() =
        runTest(dispatcher) {
            val applied = MutableStateFlow(growthView(Axis.DISTANCE))
            val repository = GrowthRepository(applied, initialDelayMs = 100)
            val vm = model(repository)
            val emissions = mutableListOf<GrowthState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { emissions += it } }
            runCurrent()
            assertEquals(GrowthState(), vm.state.value)
            advanceTimeBy(100)
            runCurrent()
            val firstLoaded = emissions.lastIndex
            val initial = vm.state.value
            vm.selectAxis(Axis.RECORD)
            runCurrent()
            assertEquals(initial, vm.state.value)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(
                Axis.RECORD,
                vm.state.value.view!!
                    .axis,
            )
            vm.selectTargetDistance(3_000.0)
            runCurrent()
            assertEquals(
                5_000.0,
                vm.state.value.view!!
                    .targetDistanceMeters,
            )
            advanceTimeBy(100)
            runCurrent()
            assertEquals(
                3_000.0,
                vm.state.value.view!!
                    .targetDistanceMeters,
            )
            val selected = vm.state.value
            applied.value = applied.value.copy(availableTargetDistancesMeters = listOf(5_000.0))
            runCurrent()
            assertEquals(Axis.RECORD to null, repository.calls.last())
            assertEquals(selected, vm.state.value)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(
                5_000.0,
                vm.state.value.view!!
                    .targetDistanceMeters,
            )
            val correctedDistance = vm.state.value
            applied.value = applied.value.copy(availableAxes = listOf(Axis.DURATION), axis = Axis.DURATION)
            runCurrent()
            assertEquals(null to null, repository.calls.last())
            assertEquals(correctedDistance, vm.state.value)
            advanceTimeBy(100)
            runCurrent()
            assertEquals(
                Axis.DURATION,
                vm.state.value.view!!
                    .axis,
            )
            assertTrue(emissions.drop(firstLoaded).all { it.view != null && !it.failed })
        }

    @Test
    fun `synchronous unavailable port is an error and retry can collect a working port`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(growthView(Axis.DISTANCE)))
            repository.unavailable = true
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertTrue(vm.state.value.failed)
            repository.unavailable = false
            vm.retry()
            runCurrent()
            assertFalse(vm.state.value.failed)
            assertEquals(
                Axis.DISTANCE,
                vm.state.value.view!!
                    .axis,
            )
        }

    @Test
    fun `fixed duration choice goes to observeGrowth only on the duration axis and resets when it disappears`() =
        runTest(dispatcher) {
            val applied =
                MutableStateFlow(
                    growthView(Axis.DURATION).copy(fixedDurationMs = FIXED_30, availableFixedDurationsMs = listOf(FIXED_20, FIXED_30)),
                )
            val repository = GrowthRepository(applied)
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertEquals(listOf<Long?>(null), repository.fixedCalls)
            assertEquals(
                FIXED_30,
                vm.state.value.view!!
                    .fixedDurationMs,
            )
            vm.selectFixedDuration(FIXED_20)
            runCurrent()
            assertEquals(Axis.DURATION to null, repository.calls.last())
            assertEquals(FIXED_20, repository.fixedCalls.last())
            assertEquals(
                FIXED_20,
                vm.state.value.view!!
                    .fixedDurationMs,
            )
            // 저장된 계열에 없는 고정 시간은 고르지 않는다.
            val count = repository.calls.size
            vm.selectFixedDuration(2_700_000L)
            runCurrent()
            assertEquals(count, repository.calls.size)
            applied.value = applied.value.copy(availableFixedDurationsMs = listOf(FIXED_30))
            runCurrent()
            assertEquals(null, repository.fixedCalls.last())
            assertEquals(
                FIXED_30,
                vm.state.value.view!!
                    .fixedDurationMs,
            )
            vm.selectFixedDuration(FIXED_30)
            runCurrent()
            vm.selectAxis(Axis.RECORD)
            runCurrent()
            assertEquals(Axis.RECORD to null, repository.calls.last())
            assertEquals(null, repository.fixedCalls.last())
            val beforeRecord = repository.calls.size
            vm.selectFixedDuration(FIXED_30)
            runCurrent()
            assertEquals(beforeRecord, repository.calls.size)
        }

    @Test
    fun `target distance choice stays open for the whole fixed distance axis`() =
        runTest(dispatcher) {
            val applied = MutableStateFlow(growthView(Axis.RECORD))
            val repository = GrowthRepository(applied)
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.selectTargetDistance(3_000.0)
            runCurrent()
            assertEquals(Axis.RECORD to 3_000.0, repository.calls.last())
            assertEquals(null, repository.fixedCalls.last())
            assertEquals(
                3_000.0,
                vm.state.value.view!!
                    .targetDistanceMeters,
            )
        }

    private companion object {
        const val FIXED_20 = 1_200_000L
        const val FIXED_30 = 1_800_000L
    }
}

private class GrowthRepository(
    val applied: MutableStateFlow<GrowthView>,
    val initialDelayMs: Long = 0,
) : RecordsReadRepository by UiRecordsRepository(null) {
    val calls = mutableListOf<Pair<Axis?, Double?>>()
    val fixedCalls = mutableListOf<Long?>()
    var unavailable = false

    override fun observeGrowth(
        axis: Axis?,
        targetDistanceMeters: Double?,
        fixedDurationMs: Long?,
    ): Flow<GrowthView> {
        calls += axis to targetDistanceMeters
        fixedCalls += fixedDurationMs
        if (unavailable) throw UnsupportedOperationException("growth data pending")
        return applied
            .map { view ->
                val selectedAxis = axis ?: view.axis
                view.copy(
                    axis = selectedAxis,
                    targetDistanceMeters =
                        if (selectedAxis == Axis.RECORD) {
                            targetDistanceMeters ?: view.targetDistanceMeters ?: view.availableTargetDistancesMeters.lastOrNull()
                        } else {
                            null
                        },
                    fixedDurationMs = if (selectedAxis == Axis.DURATION) fixedDurationMs ?: view.fixedDurationMs else null,
                )
            }.onStart { delay(initialDelayMs) }
    }
}
