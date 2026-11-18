package com.learnrun.core.data.tracking

import com.learnrun.core.data.location.FusedLocationSource
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.tracking.LocationUpdates
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** release·benchmark 위치·시계 바인딩. 실제 위치와 시스템 시계만 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class TrackingInputDataModule {
    @Binds
    abstract fun locationUpdates(source: FusedLocationSource): LocationUpdates

    companion object {
        @Provides
        @Singleton
        fun clock(): Clock = SystemClock
    }
}
