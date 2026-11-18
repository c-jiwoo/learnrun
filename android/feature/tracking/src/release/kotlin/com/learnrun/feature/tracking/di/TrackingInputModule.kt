package com.learnrun.feature.tracking.di

import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.feature.tracking.source.AndroidMonotonicClock
import com.learnrun.feature.tracking.source.BarometerSource
import com.learnrun.feature.tracking.source.BatteryBroadcastSource
import com.learnrun.feature.tracking.source.StepCounterSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** release·benchmark 입력 바인딩. 실제 센서·시계만 쓴다. debug는 같은 이름의 모듈이 015 시뮬레이터 전환형으로 감싼다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class TrackingInputModule {
    @Binds
    @Singleton
    abstract fun monotonicClock(clock: AndroidMonotonicClock): MonotonicClock

    @Binds
    abstract fun stepReadings(source: StepCounterSource): StepReadings

    @Binds
    abstract fun pressureReadings(source: BarometerSource): PressureReadings

    @Binds
    abstract fun batteryLevels(source: BatteryBroadcastSource): BatteryLevels

    companion object {
        // runner·음성 큐가 기다리는 시간은 실제 시간이다.
        @Provides
        fun runWaiter(): RunWaiter = RunWaiter.REAL

        // 시작 날씨만 쓴다.
        @Provides
        fun weatherUpdates(): WeatherUpdates = WeatherUpdates.NONE
    }
}
