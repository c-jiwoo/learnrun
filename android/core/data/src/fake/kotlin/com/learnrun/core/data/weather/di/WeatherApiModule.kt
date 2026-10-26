package com.learnrun.core.data.weather.di

import com.learnrun.core.data.weather.remote.FakeWeatherApi
import com.learnrun.core.data.weather.remote.WeatherApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeWeatherApi를 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
object WeatherApiModule {
    @Provides
    @Singleton
    fun weatherApi(clock: Clock): WeatherApi = FakeWeatherApi(clock)
}
