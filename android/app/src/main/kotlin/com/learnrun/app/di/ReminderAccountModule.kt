package com.learnrun.app.di

import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.data.auth.StoredAccountOpener
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 012 리마인더 receiver가 화면 없이 마지막 로그인 계정 DB를 열 때 쓰는 계정 저장소(S15P31E104-431).
 * core:data는 Optional로만 받는다. wear는 계정 저장소(FCM 토큰 등)를 그래프에 두지 않으므로 app에서만 넣는다.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReminderAccountModule {
    @Binds
    abstract fun storedAccountOpener(impl: AuthRepositoryImpl): StoredAccountOpener
}
