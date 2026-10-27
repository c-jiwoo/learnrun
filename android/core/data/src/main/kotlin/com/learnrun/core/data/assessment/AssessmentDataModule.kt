package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.LadderReplacementRule
import com.learnrun.core.domain.stage.LadderRules
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.Optional
import javax.inject.Singleton

/**
 * 003 측정 저장소 주입. 004 [LadderRules]·[LadderReplacementRule]이 아직 없으면 비워 둔다.
 * 그때 추천이 필요한 저장은 Unavailable이고, 선택 전 목표 변경 판단은 하지 않는다.
 */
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
        stages: StageRepository,
        profiles: ProfileRepository,
        ladderRules: Optional<LadderRules>,
        replacementRule: Optional<LadderReplacementRule>,
    ): AssessmentRepositoryImpl =
        AssessmentRepositoryImpl(databases, outbox, clock, ids, stages, profiles, ladderRules.orElse(null), replacementRule.orElse(null))

    // app의 Application이 install해야 선택 전 목표 변경을 감지한다(T040).
    @Provides
    @Singleton
    fun pendingProposalRefresher(
        databases: UserDatabaseProvider,
        outbox: OutboxWriter,
        ids: IdGenerator,
        profiles: ProfileRepository,
        ladderRules: Optional<LadderRules>,
        replacementRule: Optional<LadderReplacementRule>,
    ): PendingProposalRefresher =
        PendingProposalRefresher(
            databases = databases,
            outbox = outbox,
            ids = ids,
            profiles = profiles,
            ladderRules = ladderRules.orElse(null),
            replacementRule = replacementRule.orElse(null),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AssessmentDataBindings {
    @BindsOptionalOf
    abstract fun ladderRules(): LadderRules

    @BindsOptionalOf
    abstract fun ladderReplacementRule(): LadderReplacementRule

    @Binds
    abstract fun assessmentRepository(impl: AssessmentRepositoryImpl): AssessmentRepository
}
