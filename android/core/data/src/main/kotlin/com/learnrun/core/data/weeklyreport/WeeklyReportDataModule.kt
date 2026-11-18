package com.learnrun.core.data.weeklyreport

import android.content.Context
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** 018 주간 리포트 저장소 주입. WeeklyReportApi는 010 FeedbackApi처럼 flavor별 WeeklyReportApiModule이 내준다. */
@Module
@InstallIn(SingletonComponent::class)
object WeeklyReportDataModule {
    @Provides
    @IntoSet
    fun readMutation(mutation: WeeklyReportReadMutation): RegisteredMutation<*> = mutation

    @Provides
    fun weeklyReportRefreshScheduler(
        @ApplicationContext context: Context,
    ): WeeklyReportRefreshScheduler = WorkManagerWeeklyReportRefreshScheduler(context)

    @Provides
    @Singleton
    fun weeklyReportRepository(
        databases: UserDatabaseProvider,
        api: WeeklyReportApi,
        syncCoordinator: SyncCoordinator,
        clock: Clock,
        outbox: OutboxWriter,
    ): WeeklyReportRepository =
        DefaultWeeklyReportRepository(
            databases = databases,
            api = api,
            syncCoordinator = syncCoordinator,
            clock = clock,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            outbox = outbox,
        )
}
