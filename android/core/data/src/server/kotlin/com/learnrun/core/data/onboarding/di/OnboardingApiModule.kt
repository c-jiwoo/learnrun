package com.learnrun.core.data.onboarding.di

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** server flavor: 001 ApiModule의 OkHttpClient(인증·토큰 갱신 포함)로 같은 서버에 붙는다. */
@Module
@InstallIn(SingletonComponent::class)
object OnboardingApiModule {
    @Provides
    @Singleton
    fun onboardingApi(client: OkHttpClient): OnboardingApi = OnboardingApi.create(BuildConfig.API_BASE_URL, client)
}
