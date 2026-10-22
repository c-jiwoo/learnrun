package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.ReportResult as PortReportResult

/**
 * 종료 처리 5단계 저장(contracts/result-values.md). 001 report 영역([PortReportResult], outbox 포함)과
 * 기기 보조값 [ReportDetail]을 같은 계정 DB의 한 트랜잭션에 쓴다. 하나라도 실패하면 둘 다 쓰지 않는다.
 * 구현은 `core/data/report`에 두고, `RunRepository.supplementReport`와 [ReportDetailRepository.save]를 묶는다.
 */
fun interface FinalReportWriter {
    suspend fun write(
        runId: RunId,
        report: PortReportResult,
        detail: ReportDetail,
    ): DomainResult<Unit>
}
