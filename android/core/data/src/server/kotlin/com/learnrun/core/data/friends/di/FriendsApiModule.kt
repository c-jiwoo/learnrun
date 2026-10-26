package com.learnrun.core.data.friends.di

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.friends.FriendsApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** server flavor: 001 ApiModule의 OkHttpClient(인증·토큰 갱신 포함)로 같은 서버에 붙는다. */
@Module
@InstallIn(SingletonComponent::class)
object FriendsApiModule {
    @Provides
    @Singleton
    fun friendsApi(client: OkHttpClient): FriendsApi = FriendsApi.create(BuildConfig.API_BASE_URL, client)
}
