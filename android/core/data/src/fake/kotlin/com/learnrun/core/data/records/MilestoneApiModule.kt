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
object MilestoneApiModule {
    @Provides
    @Singleton
    fun milestoneApi(
        databases: UserDatabaseProvider,
        clock: Clock,
    ): MilestoneApi = FakeMilestoneApi(databases, clock)
}
