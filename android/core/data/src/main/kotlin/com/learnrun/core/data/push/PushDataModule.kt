package com.learnrun.core.data.push

import android.content.Context
import com.learnrun.core.data.auth.LogoutHook
import com.learnrun.core.data.permission.AndroidPermissionStateProvider
import com.learnrun.core.domain.port.AuthRepository
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/** FCM token 등록 주입. PushApi는 flavor별 PushApiModule이, FcmTokenSource는 Firebase 의존성이 있는 app 모듈이 내준다. */
@Module
@InstallIn(SingletonComponent::class)
object PushDataModule {
    @Provides
    @Singleton
    fun pushTokenRegistrar(
        @ApplicationContext context: Context,
        api: PushApi,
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

    /** 로그아웃 직전 push 기기 삭제. registrar가 AuthRepository를 받아 순환이 생기므로 Lazy로 늦게 꺼낸다. */
    @Provides
    @IntoSet
    fun pushDeviceLogoutHook(registrar: Lazy<PushTokenRegistrar>): LogoutHook = LogoutHook { registrar.get().unregister() }

    private const val APP_VERSION_MAX = 64
}
