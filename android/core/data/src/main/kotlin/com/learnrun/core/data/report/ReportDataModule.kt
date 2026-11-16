package com.learnrun.core.data.report

import android.content.Context
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.report.AssessmentRecordSource
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.report.PerceivedExertionWriter
import com.learnrun.core.domain.report.ReleaseStaleUploadHolds
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportUpdateWriter
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.UploadHoldRepository
import com.learnrun.core.domain.report.card.CardImageSweeper
import com.learnrun.core.domain.report.card.RecordCardRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    @Binds
    @Singleton
    abstract fun uploadHoldRepository(impl: UploadHoldRepositoryImpl): UploadHoldRepository

    @Binds
    abstract fun finalReportWriter(impl: FinalReportWriterImpl): FinalReportWriter

    @Binds
    abstract fun perceivedExertionWriter(impl: PerceivedExertionWriterImpl): PerceivedExertionWriter

    @Binds
    abstract fun reportUpdateWriter(impl: ReportUpdateWriterImpl): ReportUpdateWriter

    @Binds
    abstract fun resultLevelGuideSource(impl: ResultLevelGuideSourceImpl): ResultLevelGuideSource

    @Binds
    abstract fun storedGapSource(impl: StoredGapSourceImpl): StoredGapSource

    @Binds
    abstract fun assessmentRecordSource(impl: AssessmentRecordSourceImpl): AssessmentRecordSource
}

/** 짧은 기록 전송 보류 해제(T087)와 끊긴 종료 처리 마무리. domain use case는 Inject를 모르므로 여기서 만든다. */
@Module
@InstallIn(SingletonComponent::class)
object UploadHoldModule {
    @Provides
    fun reportStageFinalizer(applier: com.learnrun.core.data.stage.JudgementApplier): com.learnrun.core.domain.report.ReportStageFinalizer =
        com.learnrun.core.domain.report
            .ReportStageFinalizer { applier.finalizeRun(it) }

    @Provides
    fun releaseStaleUploadHolds(holds: UploadHoldRepository): ReleaseStaleUploadHolds = ReleaseStaleUploadHolds(holds)

    @Provides
    @Singleton
    fun uploadHoldStartup(
        databases: UserDatabaseProvider,
        releaseStale: ReleaseStaleUploadHolds,
    ): UploadHoldStartup = UploadHoldStartup(databases, releaseStale, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    /** [CardImageSweeper]는 feature:report가 바인딩한다(카드 이미지 파일은 feature:report가 쓴다). */
    @Provides
    @Singleton
    fun recordCardImageStartup(
        @ApplicationContext context: Context,
        databases: UserDatabaseProvider,
        sweeper: CardImageSweeper,
    ): RecordCardImageStartup =
        RecordCardImageStartup(
            databases = databases,
            sweeper = sweeper,
            accountDatabases = { RecordCardImageStartup.countAccountDatabases(context.databaseList()) },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )

    /** [PendingReportFinalizer]는 feature:report가 바인딩한다(종료 처리 순서는 feature:report에 있다). */
    @Provides
    @Singleton
    fun pendingReportStartup(
        databases: UserDatabaseProvider,
        finalizer: PendingReportFinalizer,
    ): PendingReportStartup = PendingReportStartup(databases, finalizer, CoroutineScope(SupervisorJob() + Dispatchers.IO))
}
