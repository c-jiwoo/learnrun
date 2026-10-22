package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunRecord

/**
 * report 영역 일부를 바꾸는 port(T059). 결과 화면의 추천 재계산과 "알겠어요" 저장이 쓴다.
 *
 * 구현은 같은 계정 DB의 한 트랜잭션 안에서 최신 run을 읽어 [change]에 넘기고, 돌려받은 report를 `RunRepository.supplementReport`로 쓴다.
 * [PerceivedExertionWriter]와 같은 이유다: `supplementReport`는 report 전체를 바꾸므로, 트랜잭션 밖에서 읽은 스냅샷을 쓰면
 * 그 사이 다른 경로(011 기록 상세의 체감 강도 저장 등)가 바꾼 값을 되돌린다.
 * [change]는 트랜잭션 안에서 불리므로 같은 계정 DB의 저장소(`ReportDetailRepository.get` 등)를 불러도 같은 트랜잭션으로 읽는다.
 * run이 없거나 [change]가 null을 돌려주면 쓰지 않고 Success다. 구현은 `core/data/report`에 둔다.
 */
fun interface ReportUpdateWriter {
    suspend fun update(
        runId: RunId,
        change: suspend (RunRecord) -> Report?,
    ): DomainResult<Unit>
}
