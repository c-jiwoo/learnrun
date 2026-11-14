package com.learnrun.core.data.avatar

import com.learnrun.core.data.auth.AccountDeletionHook
import com.learnrun.core.data.auth.LogoutHook
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** 로그아웃·계정 삭제 때 기기에 남은 본인 프로필 사진 캐시를 비운다(019 FR-021). 계정 DB를 지우는 흐름과 같은 때다. */
@Module
@InstallIn(SingletonComponent::class)
object AvatarDataModule {
    @Provides
    @IntoSet
    fun avatarLogoutHook(avatars: Lazy<AvatarRepositoryImpl>): LogoutHook = LogoutHook { userId -> avatars.get().clearCache(userId) }

    @Provides
    @IntoSet
    fun avatarDeletionHook(avatars: Lazy<AvatarRepositoryImpl>): AccountDeletionHook =
        AccountDeletionHook { userId -> avatars.get().clearCache(userId) }
}
