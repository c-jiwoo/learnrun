package com.learnrun.app.push

import com.learnrun.core.data.friends.push.FcmTokenSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** core:data PushTokenRegistrar가 쓰는 FCM token 출처. Firebase 의존성은 app 모듈에만 둔다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class PushModule {
    @Binds
    abstract fun fcmTokenSource(impl: FirebaseFcmTokenSource): FcmTokenSource
}
