package com.learnrun.core.data.di

import android.content.Context
import com.learnrun.core.data.auth.AccountRebuildMarks
import com.learnrun.core.data.auth.FakeGoogleCredentialAdapter
import com.learnrun.core.data.auth.GoogleCredentialAdapter
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.network.FakeServerStore
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.sync.SessionRefresher
import com.learnrun.core.data.sync.TokenStoreSessionRefresher
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Provider
import javax.inject.Singleton

/** fake flavor: 서버 없이 FakeFoundationApi를 쓴다. OkHttp가 없으므로 401 refresh는 SyncCoordinator가 직접 한다. */
@Module
@InstallIn(SingletonComponent::class)
object ApiModule {
    // 가짜 서버 상태는 앱을 다시 켜도 남게 앱 files에 저장한다(S15P31E104-342).
    @Provides
    @Singleton
    fun fakeServerStore(
        @ApplicationContext context: Context,
    ): FakeServerStore = FakeServerStore(File(context.filesDir, FakeServerStore.DIRECTORY))

    // 저장된 상태가 없으면(처음 실행·앱 데이터 삭제 뒤) 가입 단계를 거치게 신규 계정 상태로 시작한다.
    @Provides
    @Singleton
    fun foundationApi(
        clock: Clock,
        store: FakeServerStore,
    ): FoundationApi = FakeFoundationApi(clock, store = store).apply { if (!restored) requireSignup() }

    @Provides
    @Singleton
    fun googleCredentialAdapter(): GoogleCredentialAdapter = FakeGoogleCredentialAdapter()

    // fake는 고정 계정이라 다른 계정 데이터가 섞일 수 없다. 다시 받으면 로컬 테스트 데이터만 잃는다.
    @Provides
    @Singleton
    fun accountRebuildMarks(): AccountRebuildMarks = AccountRebuildMarks.AlwaysDone

    @Provides
    @Singleton
    fun sessionRefresher(
        tokenStore: TokenStore,
        api: Provider<FoundationApi>,
    ): SessionRefresher = TokenStoreSessionRefresher(tokenStore) { api.get() }
}
