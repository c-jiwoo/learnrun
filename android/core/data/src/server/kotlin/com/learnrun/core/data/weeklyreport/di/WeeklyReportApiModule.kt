package com.learnrun.core.data.weeklyreport.di

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.weeklyreport.WeeklyReportApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** server flavor: 001 ApiModule의 OkHttpClient(인증·토큰 갱신 포함)로 같은 서버에 붙는다. */
@Module
@InstallIn(SingletonComponent::class)
object WeeklyReportApiModule {
    @Provides
    @Singleton
    fun weeklyReportApi(client: OkHttpClient): WeeklyReportApi = WeeklyReportApi.create(BuildConfig.API_BASE_URL, client)
}
