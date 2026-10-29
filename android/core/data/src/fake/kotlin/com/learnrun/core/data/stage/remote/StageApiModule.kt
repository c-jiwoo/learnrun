package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.FakeServerStore
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StageApiModule {
    @Provides
    @Singleton
    fun stageApi(
        databases: UserDatabaseProvider,
        foundation: FoundationApi,
        clock: Clock,
        store: FakeServerStore,
    ): StageApi = FakeStageApi({ databases.currentUserId() }, { foundation }, clock, store)
}
