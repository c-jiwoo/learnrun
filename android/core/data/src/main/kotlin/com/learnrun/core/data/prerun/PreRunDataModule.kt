package com.learnrun.core.data.prerun

import com.learnrun.core.data.network.AndroidNetworkAvailability
import com.learnrun.core.data.network.NetworkAvailability
import com.learnrun.core.data.prerun.location.GpsFixMonitor
import com.learnrun.core.data.weather.WeatherRepositoryImpl
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.PreRunGpsMonitor
import com.learnrun.core.domain.prerun.WeatherRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 앱은 domain port로 준비 초안을 받고 계정별 Room 접근은 data 구현에 맡긴다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class PreRunDataModule {
    @Binds
    abstract fun gps(implementation: GpsFixMonitor): PreRunGpsMonitor

    @Binds
    @Singleton
    abstract fun drafts(implementation: PreRunDraftRepositoryImpl): PreRunDraftRepository

    @Binds
    @Singleton
    abstract fun weather(implementation: WeatherRepositoryImpl): WeatherRepository

    @Binds
    abstract fun network(implementation: AndroidNetworkAvailability): NetworkAvailability
}
