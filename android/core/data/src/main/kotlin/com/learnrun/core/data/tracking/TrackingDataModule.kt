package com.learnrun.core.data.tracking

import com.learnrun.core.data.location.FusedLocationSource
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.RunStartStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 006 저장·위치 port 구현 주입. feature:tracking은 core:data를 직접 보지 못해 이 port로 받는다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class TrackingDataModule {
    @Binds
    abstract fun locationUpdates(source: FusedLocationSource): LocationUpdates

    @Binds
    abstract fun runSessionStore(writer: RunCheckpointWriter): RunSessionStore

    @Binds
    abstract fun runStartStore(writer: RunStartWriter): RunStartStore
}
