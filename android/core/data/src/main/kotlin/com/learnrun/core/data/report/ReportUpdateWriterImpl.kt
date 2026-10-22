package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.ReportUpdateWriter
import javax.inject.Inject

/**
 * 열린 계정 DB의 한 `withTransaction` 안에서 최신 run을 DAO로 읽고, 바뀐 report를 `RunRepository.supplementReport`로 쓴다.
 * [PerceivedExertionWriterImpl]과 같은 방식이라 안쪽 트랜잭션은 바깥 트랜잭션에 합쳐진다.
 */
class ReportUpdateWriterImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val runs: RunRepository,
    ) : ReportUpdateWriter {
        override suspend fun update(
            runId: RunId,
            change: suspend (RunRecord) -> Report?,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val latest = db.runDao().getAggregate(runId.toString())?.toDomain() ?: return@transact DomainResult.Success(Unit)
                    val changed = change(latest) ?: return@transact DomainResult.Success(Unit)
                    runs.supplementReport(runId, ReportResult(changed))
                }
            }
    }
