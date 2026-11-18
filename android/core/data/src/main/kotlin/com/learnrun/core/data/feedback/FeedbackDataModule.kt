package com.learnrun.core.data.feedback

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.SyncCoordinator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** 010 저장소 주입. FeedbackApi는 flavor별 FeedbackApiModule이 내준다. 증분 조회를 이어 부르는 scope는 앱과 수명이 같다. */
@Module
@InstallIn(SingletonComponent::class)
object FeedbackDataModule {
    @Provides
    @IntoSet
    fun reactionMutation(mutation: FeedbackReactionMutation): RegisteredMutation<*> = mutation

    @Provides
    @Singleton
    fun feedbackRepository(
        databases: UserDatabaseProvider,
        api: FeedbackApi,
        syncCoordinator: SyncCoordinator,
        consents: ConsentRepository,
        clock: Clock,
        outbox: OutboxWriter,
    ): FeedbackRepository =
        DefaultFeedbackRepository(
            databases = databases,
            api = api,
            syncCoordinator = syncCoordinator,
            consents = consents,
            clock = clock,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            outbox = outbox,
        )
}
