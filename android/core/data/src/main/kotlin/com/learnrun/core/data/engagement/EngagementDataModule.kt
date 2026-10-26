package com.learnrun.core.data.engagement

import com.learnrun.core.data.sync.SyncStep
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds

/** 012 core:data 구현 연결. 하위 동기화 단계는 각 User Story가 `@IntoSet`으로 더한다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class EngagementDataModule {
    @Binds
    @IntoSet
    abstract fun engagementSyncStep(step: EngagementSyncStep): SyncStep

    @Multibinds
    abstract fun engagementSyncParts(): Set<EngagementSyncPart>
}
