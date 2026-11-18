package com.learnrun.core.data.onboarding.di

import com.learnrun.core.data.network.FakeServerStore
import com.learnrun.core.data.onboarding.remote.FakeOnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeOnboardingApi를 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
object OnboardingApiModule {
    @Provides
    @Singleton
    fun onboardingApi(
        clock: Clock,
        store: FakeServerStore,
    ): OnboardingApi = FakeOnboardingApi(clock, store = store)
}
