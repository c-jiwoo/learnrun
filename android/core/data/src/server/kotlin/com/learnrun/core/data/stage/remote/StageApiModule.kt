package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StageApiModule {
    @Provides
    @Singleton
    fun stageApi(client: OkHttpClient): StageApi = StageApi.create(BuildConfig.API_BASE_URL, client)
}
