package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.domain.report.PerceivedExertionWriter
import javax.inject.Inject

/**
 * 열린 계정 DB의 한 `withTransaction` 안에서 최신 report를 읽고 체감 강도만 바꿔 `RunRepository.supplementReport`로 쓴다.
 * 읽기를 관찰 Flow가 아니라 같은 트랜잭션의 DAO 조회로 해서, 그 사이 다른 경로가 바꾼 report 값을 옛 스냅샷으로 되돌리지 않는다.
 * `supplementReport`도 같은 계정 DB를 쓰므로 안쪽 트랜잭션은 바깥 트랜잭션에 합쳐진다([FinalReportWriterImpl]과 같은 방식).
 */
class PerceivedExertionWriterImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val runs: RunRepository,
    ) : PerceivedExertionWriter {
        override suspend fun update(
            runId: RunId,
            level: Int,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val latest = db.runDao().getAggregate(runId.toString())?.toDomain()
                    PerceivedExertionRule.apply(latest, level).flatMap { changed ->
                        if (changed == null) DomainResult.Success(Unit) else runs.supplementReport(runId, ReportResult(changed))
                    }
                }
            }
    }
