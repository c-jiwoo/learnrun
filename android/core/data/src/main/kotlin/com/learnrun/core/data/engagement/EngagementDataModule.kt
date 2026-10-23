package com.learnrun.core.data.engagement

import com.learnrun.core.data.stage.RunFinalizedHook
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

    @Binds
    abstract fun xpRepository(impl: DefaultXpRepository): com.learnrun.core.domain.engagement.XpRepository

    // 서버 확정 XP 행 수신(T024).
    @Binds
    @IntoSet
    abstract fun xpAwardSyncPart(part: XpAwardSyncPart): EngagementSyncPart

    // 판정 확정 직후 XP 임시 행(T021).
    @Binds
    @IntoSet
    abstract fun xpAwardWriter(writer: XpAwardWriter): RunFinalizedHook
}
