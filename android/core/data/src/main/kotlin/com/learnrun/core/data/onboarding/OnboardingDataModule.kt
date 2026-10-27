package com.learnrun.core.data.onboarding

import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.OnboardingRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/**
 * 002 온보딩 저장소 주입. DAO는 열린 계정 DB에서 꺼내 쓰므로 따로 주입하지 않는다.
 * OnboardingApi는 flavor별 OnboardingApiModule이 준다(fake는 FakeOnboardingApi, server는 Retrofit).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OnboardingDataModule {
    @Binds
    @IntoSet
    abstract fun onboardingMutation(impl: OnboardingMutation): RegisteredMutation<*>

    @Binds
    @Singleton
    abstract fun onboardingRepository(impl: OnboardingRepositoryImpl): OnboardingRepository

    @Binds
    @Singleton
    abstract fun goalSettingsRepository(impl: GoalSettingsRepositoryImpl): GoalSettingsRepository
}
