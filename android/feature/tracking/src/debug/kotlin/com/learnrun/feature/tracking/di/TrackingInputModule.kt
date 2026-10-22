package com.learnrun.feature.tracking.di

import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.simulator.inputs.SwitchingBatteryLevels
import com.learnrun.core.simulator.inputs.SwitchingMonotonicClock
import com.learnrun.core.simulator.inputs.SwitchingPressureReadings
import com.learnrun.core.simulator.inputs.SwitchingRunWaiter
import com.learnrun.core.simulator.inputs.SwitchingStepReadings
import com.learnrun.core.simulator.inputs.SwitchingWatchLiveData
import com.learnrun.core.simulator.inputs.SwitchingWeatherUpdates
import com.learnrun.feature.tracking.source.AndroidMonotonicClock
import com.learnrun.feature.tracking.source.BarometerSource
import com.learnrun.feature.tracking.source.BatteryBroadcastSource
import com.learnrun.feature.tracking.source.StepCounterSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * debug 입력 바인딩. 평소에는 실제 센서·시계를 그대로 쓰고, 015 시뮬레이터가 `SwitchableTrackingInputs`에 가상 입력을 설치한 동안만 그쪽으로 바꾼다.
 * release는 같은 이름의 모듈이 실제 구현만 바인딩한다.
 */
@Module
@InstallIn(SingletonComponent::class)
object TrackingInputModule {
    @Provides
    @Singleton
    fun monotonicClock(real: AndroidMonotonicClock): MonotonicClock = SwitchingMonotonicClock(real)

    @Provides
    @Singleton
    fun stepReadings(real: StepCounterSource): StepReadings = SwitchingStepReadings(real)

    @Provides
    @Singleton
    fun pressureReadings(real: BarometerSource): PressureReadings = SwitchingPressureReadings(real)

    @Provides
    @Singleton
    fun batteryLevels(real: BatteryBroadcastSource): BatteryLevels = SwitchingBatteryLevels(real)

    @Provides
    @Singleton
    fun runWaiter(): RunWaiter = SwitchingRunWaiter(RunWaiter.REAL)

    @Provides
    @Singleton
    fun weatherUpdates(): WeatherUpdates = SwitchingWeatherUpdates(WeatherUpdates.NONE)

    // 013 워치 구현이 아직 없어 실제 모드에서는 아무것도 내지 않는다. 013이 붙으면 그 구현을 real로 넘긴다.
    @Provides
    @Singleton
    fun watchLiveData(): WatchLiveData = SwitchingWatchLiveData(null)
}
