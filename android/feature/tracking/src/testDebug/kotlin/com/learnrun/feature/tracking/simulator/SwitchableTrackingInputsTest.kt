package com.learnrun.feature.tracking.simulator

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.simulator.inputs.SimulatedInputs
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.inputs.SwitchingBatteryLevels
import com.learnrun.core.simulator.inputs.SwitchingClock
import com.learnrun.core.simulator.inputs.SwitchingLocationUpdates
import com.learnrun.core.simulator.inputs.SwitchingMonotonicClock
import com.learnrun.core.simulator.inputs.SwitchingStepReadings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

// T014: debug 빌드의 전환형 입력. 가상 모드에는 실제 값이 섞이지 않고, 해제 뒤에는 실제 입력으로 돌아오며, 이전 세대의 늦은 값은 버린다.
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchableTrackingInputsTest {
    private val realSteps = FakeStepReadings()
    private val simSteps = FakeStepReadings()
    private val realLocation = FakeLocationUpdates()
    private val simLocation = FakeLocationUpdates()
    private val realBattery = FakeBatteryLevels()
    private val simBattery = FakeBatteryLevels()

    private val steps = SwitchingStepReadings(realSteps)
    private val location = SwitchingLocationUpdates(realLocation)
    private val battery = SwitchingBatteryLevels(realBattery)
    private val clock = SwitchingClock(FixedClock(REAL_NOW))
    private val monotonic = SwitchingMonotonicClock(FixedMonotonic(nanos = 1L, boot = 1))

    private fun simulated() =
        SimulatedInputs(
            location = simLocation,
            monotonic = FixedMonotonic(nanos = 99L, boot = 7),
            clock = FixedClock(SIM_NOW),
            waiter = RunWaiter.REAL,
            steps = simSteps,
            pressure = NoPressure,
            battery = simBattery,
            weather = WeatherUpdates.NONE,
            watch = NoWatch,
        )

    @AfterEach
    fun tearDown() = SwitchableTrackingInputs.clear()

    @Test
    fun `가상 모드 동안 실제 소스 값은 한 건도 들어오지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            SwitchableTrackingInputs.install(simulated())
            val stepValues = mutableListOf<StepReading>()
            val fixes = mutableListOf<LocationFix>()
            val levels = mutableListOf<Int>()
            steps.readings().onEach { stepValues += it }.launchIn(backgroundScope)
            location.fixes().onEach { fixes += it }.launchIn(backgroundScope)
            battery.levels().onEach { levels += it }.launchIn(backgroundScope)

            realSteps.flow.emit(StepReading(1L, 10.0))
            simSteps.flow.emit(StepReading(2L, 20.0))
            realLocation.fixes.emit(fix(1L))
            simLocation.fixes.emit(fix(2L))
            realBattery.flow.emit(90)
            simBattery.flow.emit(15)

            assertEquals(listOf(StepReading(2L, 20.0)), stepValues)
            assertEquals(listOf(fix(2L)), fixes)
            assertEquals(listOf(15), levels)
            assertEquals(SIM_NOW, clock.now())
            assertEquals(99L, monotonic.elapsedRealtimeNanos())
            assertEquals(7, monotonic.bootCount())
            assertTrue(steps.available)
        }

    @Test
    fun `실행이 끝나 가상 입력을 해제하면 실제 입력이 정상 동작한다`() =
        runTest(UnconfinedTestDispatcher()) {
            SwitchableTrackingInputs.install(simulated())
            SwitchableTrackingInputs.clear()

            val stepValues = mutableListOf<StepReading>()
            steps.readings().onEach { stepValues += it }.launchIn(backgroundScope)
            simSteps.flow.emit(StepReading(2L, 20.0))
            realSteps.flow.emit(StepReading(3L, 30.0))

            assertEquals(listOf(StepReading(3L, 30.0)), stepValues)
            assertEquals(REAL_NOW, clock.now())
            assertEquals(1L, monotonic.elapsedRealtimeNanos())
            assertEquals(1, monotonic.bootCount())
        }

    @Test
    fun `실제 모드 구독에 가상 설치 뒤 늦게 온 실제 값은 버리고 구독을 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val stepValues = mutableListOf<StepReading>()
            val job = steps.readings().onEach { stepValues += it }.launchIn(backgroundScope)
            realSteps.flow.emit(StepReading(1L, 10.0))

            val before = SwitchableTrackingInputs.generation
            SwitchableTrackingInputs.install(simulated())
            assertNotEquals(before, SwitchableTrackingInputs.generation)
            realSteps.flow.emit(StepReading(2L, 11.0))

            assertEquals(listOf(StepReading(1L, 10.0)), stepValues)
            assertTrue(job.isCompleted)
        }

    @Test
    fun `이전 시뮬레이터 실행의 늦은 가상 값은 해제 뒤 버린다`() =
        runTest(UnconfinedTestDispatcher()) {
            SwitchableTrackingInputs.install(simulated())
            val levels = mutableListOf<Int>()
            val job = battery.levels().onEach { levels += it }.launchIn(backgroundScope)
            simBattery.flow.emit(50)

            SwitchableTrackingInputs.clear()
            simBattery.flow.emit(5)

            assertEquals(listOf(50), levels)
            assertTrue(job.isCompleted)
        }

    private fun fix(nanos: Long) = LocationFix(nanos, 37.5, 127.0, null, 5.0, null)

    private class FakeStepReadings : StepReadings {
        val flow = MutableSharedFlow<StepReading>(extraBufferCapacity = 8)
        override val available = true

        override fun readings(): Flow<StepReading> = flow
    }

    private class FakeLocationUpdates : LocationUpdates {
        val fixes = MutableSharedFlow<LocationFix>(extraBufferCapacity = 8)

        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = fixes.onSubscription { onRegistered() }

        override fun availability(): Flow<LocationAvailability> = emptyFlow()
    }

    private class FakeBatteryLevels : BatteryLevels {
        val flow = MutableSharedFlow<Int>(extraBufferCapacity = 8)

        override fun levels(): Flow<Int> = flow
    }

    private class FixedClock(
        private val now: Instant,
    ) : Clock {
        override fun now(): Instant = now

        override fun zoneId(): ZoneId = ZoneOffset.UTC
    }

    private class FixedMonotonic(
        private val nanos: Long,
        private val boot: Int,
    ) : MonotonicClock {
        override fun elapsedRealtimeNanos(): Long = nanos

        override fun bootCount(): Int = boot
    }

    private object NoPressure : PressureReadings {
        override val available = false

        override fun readings(): Flow<PressureAltitude> = emptyFlow()
    }

    private object NoWatch : WatchLiveData {
        override fun samples(runId: RunId): Flow<WatchLiveSample> = emptyFlow()
    }

    private companion object {
        val REAL_NOW: Instant = Instant.parse("2026-10-23T00:00:00Z")
        val SIM_NOW: Instant = Instant.parse("2026-05-01T06:00:00Z")
    }
}
