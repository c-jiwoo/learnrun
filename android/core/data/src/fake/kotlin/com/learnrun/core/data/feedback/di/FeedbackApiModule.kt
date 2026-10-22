package com.learnrun.core.data.feedback.di

import com.learnrun.core.data.feedback.FakeFeedbackApi
import com.learnrun.core.data.feedback.FeedbackApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeFeedbackApi를 쓴다. debug 메뉴가 시나리오를 바꿀 수 있게 같은 인스턴스를 그대로 노출한다. */
@Module
@InstallIn(SingletonComponent::class)
object FeedbackApiModule {
    @Provides
    @Singleton
    fun fakeFeedbackApi(clock: Clock): FakeFeedbackApi = FakeFeedbackApi(clock)

    @Provides
    @Singleton
    fun feedbackApi(fake: FakeFeedbackApi): FeedbackApi = fake
}
