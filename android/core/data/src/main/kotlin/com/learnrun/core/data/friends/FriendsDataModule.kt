package com.learnrun.core.data.friends

import android.content.Context
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.friends.FriendNotificationChannelState
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.PendingFriendCodeStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 014 친구 저장소 주입. FriendsApi는 flavor별 FriendsApiModule이 내준다(010 FeedbackDataModule과 같은 방식). */
@Module
@InstallIn(SingletonComponent::class)
object FriendsDataModule {
    @Provides
    @Singleton
    fun friendRepository(
        databases: UserDatabaseProvider,
        api: FriendsApi,
        clock: Clock,
    ): FriendRepository = FriendRepositoryImpl(databases, api, clock)

    @Provides
    @Singleton
    fun pendingFriendCodeStore(
        @ApplicationContext context: Context,
        clock: Clock,
    ): PendingFriendCodeStore =
        SharedPrefsPendingFriendCodeStore(
            context.getSharedPreferences(SharedPrefsPendingFriendCodeStore.PREFS_NAME, Context.MODE_PRIVATE),
            clock,
        )

    @Provides
    @Singleton
    fun friendsRefreshScheduler(
        @ApplicationContext context: Context,
    ): FriendsRefreshScheduler = WorkManagerFriendsRefreshScheduler(context)

    @Provides
    fun friendNotificationChannelState(impl: AndroidFriendNotificationChannelState): FriendNotificationChannelState = impl
}
