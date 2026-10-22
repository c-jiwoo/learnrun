package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

/**
 * Room `run_report_details` 저장소(T013). 기기 보조값이라 outbox를 만들지 않는다.
 * 종료 처리에서 report 영역과 한 트랜잭션으로 묶으려면 부르는 쪽이 같은 계정 DB의 `withTransaction` 안에서 부른다.
 */
class ReportDetailRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : ReportDetailRepository {
        override fun observe(runId: RunId): Flow<ReportDetail?> =
            databases
                .observeAccount(flowOf(null)) { db, _ ->
                    db.runReportDetailDao().observe(runId.toString()).map { it?.toDomain() }
                }.distinctUntilChanged()

        override suspend fun get(runId: RunId): DomainResult<ReportDetail?> =
            databases.write { db, _ -> DomainResult.Success(db.runReportDetailDao().get(runId.toString())?.toDomain()) }

        override suspend fun save(detail: ReportDetail): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val dao = db.runReportDetailDao()
                    if (!dao.runExists(detail.runId.toString())) return@transact validationFailure(ValidationCodes.REQUIRED, "runId")
                    dao.upsert(detail.toEntity())
                    DomainResult.Success(Unit)
                }
            }

        override suspend fun closeRecommendation(
            runId: RunId,
            closedAt: Instant,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val dao = db.runReportDetailDao()
                    if (dao.get(runId.toString()) == null) return@transact validationFailure(ValidationCodes.REQUIRED, "runId")
                    dao.closeRecommendation(runId.toString(), closedAt)
                    DomainResult.Success(Unit)
                }
            }
    }
