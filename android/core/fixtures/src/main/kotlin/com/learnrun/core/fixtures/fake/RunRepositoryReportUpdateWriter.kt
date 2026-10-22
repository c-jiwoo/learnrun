package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.ReportUpdateWriter
import kotlinx.coroutines.flow.first

/**
 * 테스트용 report 부분 갱신. [RunRepository] fake에서 최신 run을 읽어 바뀐 report를 쓴다.
 * 트랜잭션이 없어 동시 쓰기는 막지 못한다. 실제 구현은 core:data `ReportUpdateWriterImpl`이다.
 */
class RunRepositoryReportUpdateWriter(
    private val runs: RunRepository,
) : ReportUpdateWriter {
    override suspend fun update(
        runId: RunId,
        change: suspend (RunRecord) -> Report?,
    ): DomainResult<Unit> {
        val latest = runs.observe(runId).first() ?: return DomainResult.Success(Unit)
        val changed = change(latest) ?: return DomainResult.Success(Unit)
        return runs.supplementReport(runId, ReportResult(changed))
    }
}
