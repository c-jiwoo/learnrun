package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * 009 기기 보조값 저장소(data-model 1절 `ReportDetail`). 구현은 `core/data/report`의 Room `run_report_details`이고 서버로 보내지 않는다.
 * run 행이 지워지면 같이 지워진다.
 */
interface ReportDetailRepository {
    fun observe(runId: RunId): Flow<ReportDetail?>

    suspend fun get(runId: RunId): DomainResult<ReportDetail?>

    /** 종료 처리에서 쓴다. 같은 runId 행이 있으면 바꾼다. run 행이 없으면 Validation(REQUIRED, "runId"). */
    suspend fun save(detail: ReportDetail): DomainResult<Unit>

    /**
     * 결과 화면을 떠날 때 추천을 확정한다. 이미 확정한 시각은 바꾸지 않는다.
     * 행이 없으면 Validation(REQUIRED, "runId").
     */
    suspend fun closeRecommendation(
        runId: RunId,
        closedAt: Instant,
    ): DomainResult<Unit>
}
