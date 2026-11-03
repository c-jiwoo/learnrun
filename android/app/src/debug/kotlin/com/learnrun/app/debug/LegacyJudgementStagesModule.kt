package com.learnrun.app.debug

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.stage.remote.StageOutbox
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.StageRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

/** 판정을 004 엔진으로 다시 계산하지 않고 받은 값 그대로 저장하는 스테이지 저장소. debug 샘플 주입의 옛 001 샘플 전용이다(S15P31E104-424). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LegacyJudgementStages

@Module
@InstallIn(SingletonComponent::class)
object LegacyJudgementStagesModule {
    // 앱 저장소(DataModule.stageRepository)와 같고 엔진만 뺀다. 012 XP 같은 판정 후속 훅과 스테이지 전송은 그대로 둔다.
    @Provides
    @Singleton
    @LegacyJudgementStages
    fun legacyJudgementStages(
        databases: UserDatabaseProvider,
        outbox: OutboxWriter,
        clock: Clock,
        idGenerator: IdGenerator,
        consents: ConsentRepository,
        finalizedHooks: Set<@JvmSuppressWildcards RunFinalizedHook>,
        stageOutbox: StageOutbox,
    ): StageRepository = StageRepositoryImpl(databases, outbox, clock, null, idGenerator, consents, finalizedHooks, stageOutbox)
}
