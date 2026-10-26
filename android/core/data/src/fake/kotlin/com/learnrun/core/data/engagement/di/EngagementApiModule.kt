package com.learnrun.core.data.engagement.di

import com.learnrun.core.data.engagement.EngagementApi
import com.learnrun.core.data.engagement.FakeEngagementApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeEngagementApi를 쓴다. debug 메뉴가 "다른 기기에서 저장"을 부를 수 있게 같은 인스턴스를 노출한다. */
@Module
@InstallIn(SingletonComponent::class)
object EngagementApiModule {
    @Provides
    @Singleton
    fun fakeEngagementApi(clock: Clock): FakeEngagementApi = FakeEngagementApi(clock)

    @Provides
    @Singleton
    fun engagementApi(fake: FakeEngagementApi): EngagementApi = fake
}
