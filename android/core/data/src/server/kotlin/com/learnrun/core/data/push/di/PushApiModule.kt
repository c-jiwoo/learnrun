package com.learnrun.core.data.push.di

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.push.PushApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** server flavor: 001 ApiModule의 OkHttpClient(인증·토큰 갱신 포함)로 같은 서버에 붙는다. */
@Module
@InstallIn(SingletonComponent::class)
object PushApiModule {
    @Provides
    @Singleton
    fun pushApi(client: OkHttpClient): PushApi = PushApi.create(BuildConfig.API_BASE_URL, client)
}
