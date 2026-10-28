package com.learnrun.core.data.friends

import android.content.Context
import com.learnrun.core.data.auth.LogoutHook
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.friends.push.FcmTokenSource
import com.learnrun.core.data.friends.push.PushTokenRegistrar
import com.learnrun.core.data.permission.AndroidPermissionStateProvider
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.friends.FriendNotificationChannelState
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.PendingFriendCodeStore
import com.learnrun.core.domain.port.AuthRepository
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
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

    /** FcmTokenSource는 Firebase 의존성이 있는 app 모듈이 내준다. */
    @Provides
    @Singleton
    fun pushTokenRegistrar(
        @ApplicationContext context: Context,
        api: FriendsApi,
        tokens: FcmTokenSource,
        auth: AuthRepository,
    ): PushTokenRegistrar =
        PushTokenRegistrar(
            api = api,
            tokens = tokens,
            auth = auth,
            deviceId = { AndroidPermissionStateProvider.deviceId(context) },
            appVersion =
                context.packageManager
                    .getPackageInfo(context.packageName, 0)
                    .versionName
                    .orEmpty()
                    .take(APP_VERSION_MAX),
        )

    /** 로그아웃 직전 push 기기 삭제(T078). registrar가 AuthRepository를 받아 순환이 생기므로 Lazy로 늦게 꺼낸다. */
    @Provides
    @IntoSet
    fun pushDeviceLogoutHook(registrar: Lazy<PushTokenRegistrar>): LogoutHook = LogoutHook { registrar.get().unregister() }

    private const val APP_VERSION_MAX = 64
}
