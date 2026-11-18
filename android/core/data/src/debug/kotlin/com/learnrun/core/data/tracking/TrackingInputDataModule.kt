package com.learnrun.core.data.tracking

import com.learnrun.core.data.location.FusedLocationSource
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.fixtures.stage.StageDebugClockActions
import com.learnrun.core.simulator.inputs.SwitchingClock
import com.learnrun.core.simulator.inputs.SwitchingLocationUpdates
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** debug 위치·시계 바인딩. 015 시뮬레이터가 가상 입력을 설치한 동안만 가상 위치·시각을 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
object TrackingInputDataModule {
    @Provides
    @Singleton
    fun locationUpdates(real: FusedLocationSource): LocationUpdates = SwitchingLocationUpdates(real)

    @Provides
    @Singleton
    fun stageDebugClock(): StageDebugClockActions = StageDebugClockActions(SwitchingClock(SystemClock))

    @Provides
    @Singleton
    fun clock(clock: StageDebugClockActions): Clock = clock
}
