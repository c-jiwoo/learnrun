package com.learnrun.core.data.di

import com.learnrun.core.data.auth.FakeGoogleCredentialAdapter
import com.learnrun.core.data.auth.GoogleCredentialAdapter
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.TokenStoreSessionRefresher
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeFoundationApi를 쓴다. OkHttp가 없으므로 401 refresh는 SyncCoordinator가 직접 한다. */
@Module
@InstallIn(SingletonComponent::class)
object ApiModule {
    // 처음 로그인하면 가입 단계를 거치게 신규 계정 상태로 시작한다.
    @Provides
    @Singleton
    fun foundationApi(clock: Clock): FoundationApi = FakeFoundationApi(clock).apply { requireSignup() }

    @Provides
    @Singleton
    fun googleCredentialAdapter(): GoogleCredentialAdapter = FakeGoogleCredentialAdapter()

    @Provides
    @Singleton
    fun sessionRefresher(
        tokenStore: TokenStore,
        api: Provider<FoundationApi>,
    ): SessionRefresher = TokenStoreSessionRefresher(tokenStore) { api.get() }
}
