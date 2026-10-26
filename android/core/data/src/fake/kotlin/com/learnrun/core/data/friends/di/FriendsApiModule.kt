package com.learnrun.core.data.friends.di

import com.learnrun.core.data.friends.FakeFriendsApi
import com.learnrun.core.data.friends.FriendsApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeFriendsApi를 쓴다. debug 메뉴가 계정을 바꿀 수 있게 같은 인스턴스를 그대로 노출한다. */
@Module
@InstallIn(SingletonComponent::class)
object FriendsApiModule {
    @Provides
    @Singleton
    fun fakeFriendsApi(clock: Clock): FakeFriendsApi = FakeFriendsApi(clock)

    @Provides
    @Singleton
    fun friendsApi(fake: FakeFriendsApi): FriendsApi = fake
}
