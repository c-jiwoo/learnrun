package com.learnrun.core.data.records

import com.learnrun.core.data.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object MilestoneApiModule {
    @Provides
    @Singleton
    fun milestoneApi(client: OkHttpClient): MilestoneApi = MilestoneApi.create(BuildConfig.API_BASE_URL, client)
}
