package com.learnrun.core.data.elevation

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.elevation.remote.ElevationApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** server flavor: 001 ApiModule의 OkHttpClient(인증·토큰 갱신 포함)에 1.5초 호출 제한·재시도 없음을 덧씌워 같은 서버에 붙는다. */
@Module
@InstallIn(SingletonComponent::class)
object ElevationApiModule {
    @Provides
    @Singleton
    fun elevationApi(client: OkHttpClient): ElevationApi = ElevationApi.create(BuildConfig.API_BASE_URL, client)
}
