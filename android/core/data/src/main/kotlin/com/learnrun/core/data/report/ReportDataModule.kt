package com.learnrun.core.data.report

import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.card.RecordCardRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 009 저장소 주입. DAO는 열린 계정 DB에서 꺼내 쓰므로 따로 주입하지 않는다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReportDataModule {
    @Binds
    @Singleton
    abstract fun reportDetailRepository(impl: ReportDetailRepositoryImpl): ReportDetailRepository

    @Binds
    @Singleton
    abstract fun recordCardRepository(impl: RecordCardRepositoryImpl): RecordCardRepository
}
