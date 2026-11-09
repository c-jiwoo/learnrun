package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.StageFinalizeResult

// 종료 처리가 부르는 다른 spec 진입점. 해당 spec 코드가 dev에 아직 없어 contracts 모양대로 여기 두고,
// 실제 구현이 들어오면 그 port로 바꾼다. 기본 Hilt 바인딩은 di/ReportModule에 있다.

/**
 * 013 "워치만" 수신 완료 확인(contracts/result-values.md 1단계). `mode=WATCH` 기록에만 묻는다.
 * false면 종료 처리는 report를 쓰지 않고 004 판정 요청으로 건너뛴다(004 `PENDING`).
 */
fun interface WatchReceiptStatus {
    suspend fun isReceiveComplete(runId: RunId): Boolean
}

/**
 * 004 판정 확정 요청(contracts/result-values.md 6단계). `StageRepository.finalizeJudgement`에 넘길 `StageDecision`은
 * 004 `StageRuleEngine`이 스테이지 상태·사다리로 계산하는 값이라 009가 만들지 않는다.
 * 기본 바인딩은 004 `ReportStageFinalizer`로 바로 판정한다. Room 감시와 겹쳐도 판정은 한 번만 적용한다.
 * 결과의 [StageFinalizeResult]로 판정이 PENDING으로 남은 이유(일시 실패, DB 없음)를 구분한다.
 */
fun interface StageJudgementRequest {
    suspend fun request(runId: RunId): StageFinalizeResult
}
