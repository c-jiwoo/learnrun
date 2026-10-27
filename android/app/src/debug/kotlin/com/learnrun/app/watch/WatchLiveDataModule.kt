package com.learnrun.app.watch

import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.simulator.inputs.SwitchingWatchLiveData
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** debug 워치 실시간 값. 평소에는 013 구현을 그대로 쓰고, 015 시뮬레이터가 가상 입력을 설치한 동안만 가상 워치 값으로 바꾼다. */
@Module
@InstallIn(SingletonComponent::class)
object WatchLiveDataModule {
    @Provides
    @Singleton
    fun watchLiveData(real: WatchLiveDataSource): WatchLiveData = SwitchingWatchLiveData(real)
}
