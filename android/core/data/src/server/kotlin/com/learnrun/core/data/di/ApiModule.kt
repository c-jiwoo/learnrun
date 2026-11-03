package com.learnrun.core.data.di

import com.learnrun.core.data.BuildConfig
import com.learnrun.core.data.auth.CredentialManagerGoogleAdapter
import com.learnrun.core.data.auth.DataResetMarkers
import com.learnrun.core.data.auth.ForegroundActivityTracker
import com.learnrun.core.data.auth.GoogleCredentialAdapter
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.db.StorageSpace
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.ApiTokenRefresher
import com.learnrun.core.data.network.AuthInterceptor
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.TokenRefreshAuthenticator
import com.learnrun.core.data.network.TransmissionBlockInterceptor
import com.learnrun.core.data.sync.SessionRefresher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.Optional
import javax.inject.Provider
import javax.inject.Singleton

/** server flavor: Retrofit으로 BuildConfig.API_BASE_URL 서버에 붙는다. */
@Module
@InstallIn(SingletonComponent::class)
object ApiModule {
    // authenticator → api → client 순환은 Provider로 늦게 받아 끊는다.
    @Provides
    @Singleton
    fun okHttpClient(
        tokenStore: TokenStore,
        api: Provider<FoundationApi>,
        space: Optional<StorageSpace>,
        resetMarkers: DataResetMarkers,
        databases: UserDatabaseProvider,
    ): OkHttpClient =
        OkHttpClient
            .Builder()
            // 015 시뮬레이터 테스트 공간에서는 어떤 요청도 운영 서버로 보내지 않는다.
            .addInterceptor(TransmissionBlockInterceptor(space.orElse(StorageSpace.DEFAULT)))
            .addInterceptor(AuthInterceptor(tokenStore, resetMarkers, openedAccount = databases::currentUserId))
            .authenticator(TokenRefreshAuthenticator(tokenStore, ApiTokenRefresher { api.get() }))
            .build()

    @Provides
    @Singleton
    fun foundationApi(client: OkHttpClient): FoundationApi = FoundationApi.create(BuildConfig.API_BASE_URL, client)

    // OkHttp authenticator가 401에서 이미 한 번 refresh했으므로 SyncCoordinator는 다시 하지 않는다.
    @Provides
    @Singleton
    fun sessionRefresher(): SessionRefresher = SessionRefresher { false }

    @Provides
    @Singleton
    fun googleCredentialAdapter(tracker: ForegroundActivityTracker): GoogleCredentialAdapter =
        CredentialManagerGoogleAdapter(tracker::current, BuildConfig.GOOGLE_SERVER_CLIENT_ID)
}
