package com.learnrun.core.data.records

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.auth.TokenStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WeightApiModule {
    @Provides
    @Singleton
    fun weightApi(
        client: OkHttpClient,
        tokens: TokenStore,
    ): WeightApi =
        WeightApi.create(BuildConfig.API_BASE_URL, client) {
            tokens.read()?.let {
                it.userId to
                    it.accessToken
            }
        }
}
