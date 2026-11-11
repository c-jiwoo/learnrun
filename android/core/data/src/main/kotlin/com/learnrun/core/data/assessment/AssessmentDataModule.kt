package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ReassessmentJourneyRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** 003 측정 저장소 주입. 첫 여정 계산은 004 [JourneyRules](StageDataModule이 제공)를 그대로 쓴다. */
@Module
@InstallIn(SingletonComponent::class)
object AssessmentDataModule {
    @Provides
    @Singleton
    fun assessmentRepository(
        databases: UserDatabaseProvider,
        outbox: OutboxWriter,
        ids: IdGenerator,
        stages: StageRepository,
        journeyRules: JourneyRules,
        reassessmentJourneys: ReassessmentJourneyRepository,
        finalizedHooks: Set<@JvmSuppressWildcards RunFinalizedHook>,
        profiles: ProfileRepository,
    ): AssessmentRepositoryImpl =
        AssessmentRepositoryImpl(
            databases,
            outbox,
            ids,
            stages,
            journeyRules,
            reassessmentJourneys,
            finalizedHooks = finalizedHooks,
            profiles = profiles,
        )

    // app의 Application이 install해야 답하기 전 목표 변경을 감지한다(T040·T101).
    @Provides
    @Singleton
    fun pendingProposalRefresher(
        databases: UserDatabaseProvider,
        outbox: OutboxWriter,
        ids: IdGenerator,
        profiles: ProfileRepository,
        journeyRules: JourneyRules,
    ): PendingProposalRefresher =
        PendingProposalRefresher(
            databases = databases,
            outbox = outbox,
            ids = ids,
            profiles = profiles,
            rules = journeyRules,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AssessmentDataBindings {
    @Binds
    abstract fun assessmentRepository(impl: AssessmentRepositoryImpl): AssessmentRepository
}
