package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.LadderRules
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Singleton

/** 003 측정 저장소 주입. 004 [LadderRules]가 아직 없으면 비워 두고 추천이 필요한 저장은 Unavailable이다. */
@Module
@InstallIn(SingletonComponent::class)
object AssessmentDataModule {
    @Provides
    @Singleton
    fun assessmentRepository(
        databases: UserDatabaseProvider,
        outbox: OutboxWriter,
        clock: Clock,
        ids: IdGenerator,
        runs: RunRepository,
        stages: StageRepository,
        profiles: ProfileRepository,
        ladderRules: Optional<LadderRules>,
    ): AssessmentRepositoryImpl = AssessmentRepositoryImpl(databases, outbox, clock, ids, runs, stages, profiles, ladderRules.orElse(null))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AssessmentDataBindings {
    @BindsOptionalOf
    abstract fun ladderRules(): LadderRules

    @Binds
    abstract fun assessmentRepository(impl: AssessmentRepositoryImpl): AssessmentRepository
}
