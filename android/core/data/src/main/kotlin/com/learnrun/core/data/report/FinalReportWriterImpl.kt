package com.learnrun.core.data.report

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportDetailRepository
import javax.inject.Inject

/**
 * report 영역·outbox(`RunRepository.supplementReport`)와 `run_report_details`를 열린 계정 DB의 한 `withTransaction`으로 쓴다.
 * 두 저장소도 같은 계정 DB를 쓰므로 안쪽 트랜잭션은 바깥 트랜잭션에 합쳐지고, 어느 쪽이 실패하든 모두 되돌린다.
 */
class FinalReportWriterImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val runs: RunRepository,
        private val details: ReportDetailRepository,
    ) : FinalReportWriter {
        override suspend fun write(
            runId: RunId,
            report: ReportResult,
            detail: ReportDetail,
        ): DomainResult<Unit> {
            if (detail.runId != runId) return validationFailure(ValidationCodes.MISMATCH, "detail.runId")
            return databases.write { db, _ ->
                db.transact {
                    runs.supplementReport(runId, report).flatMap { details.save(detail) }
                }
            }
        }
    }
