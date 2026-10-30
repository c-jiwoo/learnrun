package com.learnrun.app.watch

import com.learnrun.core.data.watch.PhoneWatchSessionBridge
import com.learnrun.core.data.watch.WatchLiveDataSource
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 006이 휴대폰+워치 달리기의 심박·케이던스를 받는다(013 T017). debug는 같은 이름의 모듈이 015 시뮬레이터 전환형으로 감싼다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class WatchLiveDataModule {
    @Binds
    abstract fun watchLiveData(impl: WatchLiveDataSource): WatchLiveData

    // 006이 휴대폰+워치 기록을 만들기 전에 워치 시작을 확인한다(013 T018). debug는 015 시뮬레이터 전환형으로 감싼다.
    @Binds
    abstract fun watchMeasurementStarter(impl: PhoneWatchSessionBridge): WatchMeasurementStarter
}
