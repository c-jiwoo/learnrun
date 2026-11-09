package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.RunId

/** 009가 수준 안내 전에 기다리는 004 판정·승급 저장 진입점. */
fun interface ReportStageFinalizer {
    suspend fun finalizeRun(runId: RunId): StageFinalizeResult
}

/** [ReportStageFinalizer.finalizeRun] 결과. 판정이 PENDING으로 남았을 때 호출자가 그 이유를 구분한다. */
enum class StageFinalizeResult {
    /** 판정을 처리했다. 확정됐거나, 의존 데이터가 없어 지금 다시 해도 PENDING인 경우다. */
    PROCESSED,

    /** Unavailable 같은 일시 실패가 한 번 다시 해도 이어졌다. 004 감시가 다음 변경 때 다시 판정한다. */
    RETRY_NEEDED,

    /** 계정 DB가 열려 있지 않거나 처리 중 다른 계정으로 바뀌었다. */
    NO_DATABASE,
}
