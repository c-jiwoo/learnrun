package com.learnrun.core.data.onboarding

import android.content.Context
import com.learnrun.core.data.health.HealthConnectPermissionStore
import com.learnrun.core.data.health.HealthConnectWeightReader
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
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

    companion object {
        @Provides
        @Singleton
        fun healthWeightReader(
            @ApplicationContext context: Context,
            permissions: HealthConnectPermissionStore,
            clock: Clock,
        ): HealthWeightReader = OnboardingHealthWeightReader(HealthConnectWeightReader(context, clock), permissions, clock)
    }
}
