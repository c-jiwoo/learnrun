package com.learnrun.core.data.records.di

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.records.DistanceMilestoneRepositoryImpl
import com.learnrun.core.data.records.MilestoneOnRunCompleted
import com.learnrun.core.data.records.RecordsReadRepositoryImpl
import com.learnrun.core.data.records.RecordsSyncAdapter
import com.learnrun.core.data.records.ResultSeenRepositoryImpl
import com.learnrun.core.data.records.RunCompletedSubscriber
import com.learnrun.core.data.records.WeightPaceNoticeRepositoryImpl
import com.learnrun.core.data.records.WeightRecordRepositoryImpl
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.data.sync.SyncStep
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import com.learnrun.core.domain.records.RecordXpReader
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.WeightPaceNoticeRepository
import com.learnrun.core.domain.records.WeightRecordRepository
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** 기존 data 구조대로 fake·server 모두 Room 저장소를 쓴다. 네트워크 교체는 flavor API가 맡는다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RecordsDataModule {
    @Binds
    @IntoSet
    abstract fun recordsSyncStep(implementation: RecordsSyncAdapter): SyncStep

    @Binds
    @Singleton
    abstract fun weightPaceNoticeRepository(implementation: WeightPaceNoticeRepositoryImpl): WeightPaceNoticeRepository

    @Binds
    @Singleton
    abstract fun weightRecordRepository(implementation: WeightRecordRepositoryImpl): WeightRecordRepository

    @Binds
    @Singleton
    abstract fun resultSeenRepository(implementation: ResultSeenRepositoryImpl): ResultSeenRepository

    @Binds
    @Singleton
    abstract fun recordsReadRepository(implementation: RecordsReadRepositoryImpl): RecordsReadRepository

    @BindsOptionalOf
    abstract fun recordXpReader(): RecordXpReader

    companion object {
        @Provides
        @Singleton
        fun distanceMilestoneRepository(
            databases: UserDatabaseProvider,
            clock: Clock,
            ids: IdGenerator,
            scheduler: SyncScheduler,
        ): DistanceMilestoneRepository = DistanceMilestoneRepositoryImpl(databases, clock, ids, scheduler = scheduler)

        @Provides
        @Singleton
        fun runCompletedSubscriber(
            runs: RunRepository,
            databases: UserDatabaseProvider,
            clock: Clock,
            milestones: MilestoneOnRunCompleted,
        ): RunCompletedSubscriber =
            RunCompletedSubscriber(runs, databases, clock, CoroutineScope(SupervisorJob() + Dispatchers.IO), milestones)
    }
}
