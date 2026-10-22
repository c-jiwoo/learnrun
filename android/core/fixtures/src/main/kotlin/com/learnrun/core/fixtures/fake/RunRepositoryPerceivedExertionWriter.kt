package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.domain.report.PerceivedExertionWriter
import kotlinx.coroutines.flow.first

/**
 * 테스트용 체감 강도 저장. [RunRepository] fake 위에서 [PerceivedExertionRule]을 그대로 적용한다.
 * 트랜잭션이 없어 동시 쓰기는 막지 못한다. 실제 구현은 core:data `PerceivedExertionWriterImpl`이다.
 */
class RunRepositoryPerceivedExertionWriter(
    private val runs: RunRepository,
) : PerceivedExertionWriter {
    override suspend fun update(
        runId: RunId,
        level: Int,
    ): DomainResult<Unit> =
        PerceivedExertionRule.apply(runs.observe(runId).first(), level).flatMap { changed ->
            if (changed == null) DomainResult.Success(Unit) else runs.supplementReport(runId, ReportResult(changed))
        }
}
