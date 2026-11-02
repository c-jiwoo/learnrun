package com.learnrun.app.simulator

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
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.simulator.inputs.SimulatedInputs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.time.Instant
import java.time.ZoneOffset

/** 아무것도 공급하지 않는 가상 입력. [com.learnrun.core.simulator.inputs.SwitchableTrackingInputs] 설치 여부만 보는 테스트가 쓴다. */
internal fun emptySimulatedInputs() =
    SimulatedInputs(
        location =
            object : LocationUpdates {
                override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = emptyFlow()

                override fun availability(): Flow<LocationAvailability> = emptyFlow()
            },
        monotonic =
            object : MonotonicClock {
                override fun elapsedRealtimeNanos() = 0L

                override fun bootCount() = 1
            },
        clock = FixedClock(Instant.parse("2026-10-30T00:00:00Z"), ZoneOffset.UTC),
        waiter = RunWaiter.REAL,
        steps =
            object : StepReadings {
                override val available = true

                override fun readings(): Flow<StepReading> = emptyFlow()
            },
        pressure =
            object : PressureReadings {
                override val available = false

                override fun readings(): Flow<PressureAltitude> = emptyFlow()
            },
        battery =
            object : BatteryLevels {
                override fun levels(): Flow<Int> = emptyFlow()
            },
        weather = WeatherUpdates.NONE,
        watch =
            object : WatchLiveData {
                override fun samples(runId: RunId): Flow<WatchLiveSample> = emptyFlow()
            },
    )
