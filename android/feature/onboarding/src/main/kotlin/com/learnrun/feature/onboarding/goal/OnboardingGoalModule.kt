package com.learnrun.feature.onboarding.goal

import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 목표 화면이 Health Connect 최근 체중을 선택적으로 받게 한다. 013 구현이 `HealthWeightReader`를 Hilt에 연결하면(002 T085)
 * 그 값을 쓰고, 연결 전에는 기본값 없이 체중을 직접 받는다.
 */
@Module
@InstallIn(SingletonComponent::class)
interface OnboardingGoalModule {
    @BindsOptionalOf
    fun healthWeightReader(): HealthWeightReader
}
