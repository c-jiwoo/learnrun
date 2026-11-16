package com.learnrun.feature.records

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.feature.records.growth.GrowthSamples
import com.learnrun.feature.records.growth.GrowthState
import com.learnrun.feature.records.growth.GrowthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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

    /** 이전 목표(거리 고정 5km) 조회가 돌려줄 성장세. 지금 여정 점을 섞어 두어 여정 거르기를 본다. */
    private fun pastSource(): GrowthView {
        val view = GrowthSamples.record()
        val line = view.series.single()
        val mixed =
            line.points.mapIndexed { index, point ->
                if (index % 2 == 0) point else point.copy(journeyId = GrowthSamples.currentJourney)
            }
        return view.copy(series = listOf(line.copy(points = mixed)))
    }

    @Test
    fun `first subscription observes current journey growth without selection`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()))
            val vm = model(repository)
            assertEquals(GrowthState(), vm.state.value)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertEquals(listOf(Call(null, null, null)), repository.calls)
            assertEquals(GrowthSamples.duration(), vm.state.value.view)
            assertFalse(vm.state.value.failed)
            assertNull(vm.state.value.past)
        }

    @Test
    fun `main view follows repository updates without requerying`() =
        runTest(dispatcher) {
            val main = MutableStateFlow(GrowthSamples.duration())
            val repository = GrowthRepository(main)
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            main.value = GrowthSamples.record()
            runCurrent()
            assertEquals(GrowthSamples.record(), vm.state.value.view)
            assertEquals(1, repository.calls.size)
        }

    @Test
    fun `openPastGoal observes that journey axis and goal and keeps only its points`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()), past = MutableStateFlow(pastSource()))
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.openPastGoal(GrowthSamples.distanceJourney)
            runCurrent()
            // HOLD·DISTANCE 여정은 1.6.0 규칙에서 거리 고정이라, 그 여정 목표 거리로 RECORD 계열을 조회한다.
            assertEquals(Call(Axis.RECORD, 5_000.0, null), repository.calls.last())
            val past = vm.state.value.past!!
            assertEquals(GrowthSamples.journeys.getValue(GrowthSamples.distanceJourney), past.journey)
            assertEquals(Axis.RECORD, past.axis)
            // 그 여정을 끝낸 목표 변경의 마지막 스테이지와 여정 종료 시각이다.
            assertEquals(3, past.lastStageNumber)
            assertEquals(GrowthSamples.journeys.getValue(GrowthSamples.distanceJourney).endedAt, past.endedAt)
            assertFalse(past.failed)
            val points = past.view!!.series.flatMap { it.points }
            assertEquals(3, points.size)
            assertTrue(points.all { it.journeyId == GrowthSamples.distanceJourney })
            // 지금 성장세는 그대로 둔다.
            assertEquals(GrowthSamples.duration(), vm.state.value.view)
        }

    @Test
    fun `openPastGoal uses fixed duration for a duration journey`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()), past = MutableStateFlow(pastSource()))
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.openPastGoal(GrowthSamples.currentJourney)
            runCurrent()
            assertEquals(Call(Axis.DURATION, null, 1_800_000L), repository.calls.last())
            val past = vm.state.value.past!!
            assertEquals(Axis.DURATION, past.axis)
            // 이 여정으로 끝난 목표 변경이 없으면 스테이지와 끝난 날은 비어 있다.
            assertNull(past.lastStageNumber)
            assertNull(past.endedAt)
            assertTrue(
                past.view!!
                    .series
                    .flatMap { it.points }
                    .all { it.journeyId == GrowthSamples.currentJourney },
            )
        }

    @Test
    fun `past goal shows loading before its view arrives`() =
        runTest(dispatcher) {
            val pastFlow = MutableStateFlow<GrowthView?>(null)
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()), pendingPast = pastFlow)
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.openPastGoal(GrowthSamples.distanceJourney)
            runCurrent()
            val loading = vm.state.value.past!!
            assertNull(loading.view)
            assertFalse(loading.failed)
            pastFlow.value = pastSource()
            runCurrent()
            assertNotNull(
                vm.state.value.past!!
                    .view,
            )
        }

    @Test
    fun `openPastGoal ignores unknown journeys and before main view loads`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()))
            val vm = model(repository)
            // 아직 구독 전이라 성장세가 없다.
            vm.openPastGoal(GrowthSamples.distanceJourney)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertNull(vm.state.value.past)
            vm.openPastGoal(GrowthSamples.id(999))
            runCurrent()
            assertNull(vm.state.value.past)
            assertEquals(listOf(Call(null, null, null)), repository.calls)
        }

    @Test
    fun `closePastGoal returns to the current growth`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()), past = MutableStateFlow(pastSource()))
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.openPastGoal(GrowthSamples.distanceJourney)
            runCurrent()
            assertNotNull(vm.state.value.past)
            vm.closePastGoal()
            runCurrent()
            assertNull(vm.state.value.past)
            assertEquals(GrowthSamples.duration(), vm.state.value.view)
        }

    @Test
    fun `main failure shows failed state and retry resubscribes`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()))
            repository.mainUnavailable = true
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            assertTrue(vm.state.value.failed)
            assertNull(vm.state.value.view)
            repository.mainUnavailable = false
            vm.retry()
            runCurrent()
            assertFalse(vm.state.value.failed)
            assertEquals(GrowthSamples.duration(), vm.state.value.view)
            assertEquals(listOf(Call(null, null, null), Call(null, null, null)), repository.calls)
        }

    @Test
    fun `past failure retry resubscribes only the past goal and keeps main view`() =
        runTest(dispatcher) {
            val pastFlow = MutableStateFlow<GrowthView?>(null)
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()), pendingPast = pastFlow)
            repository.pastUnavailable = true
            val vm = model(repository)
            val states = mutableListOf<GrowthState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { states += it } }
            runCurrent()
            vm.openPastGoal(GrowthSamples.distanceJourney)
            runCurrent()
            assertTrue(
                vm.state.value.past!!
                    .failed,
            )
            assertFalse(vm.state.value.failed)
            assertEquals(GrowthSamples.duration(), vm.state.value.view)
            states.clear()

            repository.pastUnavailable = false
            vm.retry()
            runCurrent()
            // 이전 목표 화면은 열린 채 불러오는 중이고, 지금 성장세는 다시 부르지 않는다.
            val loading = vm.state.value.past!!
            assertFalse(loading.failed)
            assertNull(loading.view)
            pastFlow.value = pastSource()
            runCurrent()
            assertNotNull(
                vm.state.value.past!!
                    .view,
            )
            // 다시 부르는 동안 성장세가 비거나 이전 목표 화면이 닫힌 적이 없다.
            assertTrue(states.isNotEmpty())
            assertTrue(states.all { it.view == GrowthSamples.duration() && it.past != null })
            assertEquals(1, repository.calls.count { it.axis == null })
            assertEquals(2, repository.calls.count { it.axis == Axis.RECORD })
        }

    @Test
    fun `main retry does not touch an open past goal that loaded`() =
        runTest(dispatcher) {
            val repository = GrowthRepository(MutableStateFlow(GrowthSamples.duration()), past = MutableStateFlow(pastSource()))
            val vm = model(repository)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect() }
            runCurrent()
            vm.openPastGoal(GrowthSamples.distanceJourney)
            runCurrent()
            assertNotNull(
                vm.state.value.past!!
                    .view,
            )
            vm.retry()
            runCurrent()
            // 이전 목표 조회가 실패하지 않았으면 다시 시도는 지금 성장세 쪽이다.
            assertEquals(2, repository.calls.count { it.axis == null })
            assertEquals(GrowthSamples.duration(), vm.state.value.view)
            assertNotNull(vm.state.value.past)
        }
}

private data class Call(
    val axis: Axis?,
    val targetDistanceMeters: Double?,
    val fixedDurationMs: Long?,
)

/** 축 없이 부르면 지금 여정 성장세를, 축을 주면 이전 목표 조회로 보고 [past]를 돌려준다. */
private class GrowthRepository(
    val main: MutableStateFlow<GrowthView>,
    val past: MutableStateFlow<GrowthView>? = null,
    val pendingPast: MutableStateFlow<GrowthView?>? = null,
) : RecordsReadRepository by UiRecordsRepository(null) {
    val calls = mutableListOf<Call>()
    var mainUnavailable = false
    var pastUnavailable = false

    override fun observeGrowth(
        axis: Axis?,
        targetDistanceMeters: Double?,
        fixedDurationMs: Long?,
    ): Flow<GrowthView> {
        calls += Call(axis, targetDistanceMeters, fixedDurationMs)
        if (axis == null) {
            if (mainUnavailable) throw UnsupportedOperationException("growth data pending")
            return main
        }
        if (pastUnavailable) throw UnsupportedOperationException("past growth pending")
        pendingPast?.let { pending ->
            return pending.filterNotNull()
        }
        return past ?: main
    }
}
