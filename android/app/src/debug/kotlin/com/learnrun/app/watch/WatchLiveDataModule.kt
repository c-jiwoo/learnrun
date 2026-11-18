package com.learnrun.app.watch

import com.learnrun.core.data.watch.PhoneWatchSessionBridge
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.simulator.inputs.SwitchingWatchLiveData
import com.learnrun.core.simulator.inputs.SwitchingWatchMeasurementStarter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** debug 워치 실시간 값·시작 확인. 평소에는 013 구현을 그대로 쓰고, 015 시뮬레이터가 가상 입력을 설치한 동안만 가상으로 바꾼다. */
@Module
@InstallIn(SingletonComponent::class)
object WatchLiveDataModule {
    @Provides
    @Singleton
    fun watchLiveData(real: WatchLiveDataSource): WatchLiveData = SwitchingWatchLiveData(real)

    // 시뮬레이터 실행 중에는 실제 워치 확인 없이 휴대폰+워치로 시작한다(015 T116). 평소에는 013 구현을 그대로 쓴다.
    @Provides
    @Singleton
    fun watchMeasurementStarter(real: PhoneWatchSessionBridge): WatchMeasurementStarter = SwitchingWatchMeasurementStarter(real)
}
