package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.Clock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WeightApiModule {
    @Provides
    @Singleton
    fun weightApi(
        databases: UserDatabaseProvider,
        clock: Clock,
    ): WeightApi = FakeWeightApi(databases, clock)
}
