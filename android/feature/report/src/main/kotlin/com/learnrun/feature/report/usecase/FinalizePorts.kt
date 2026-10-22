package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueEvaluation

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
 * 008 종료 마감(008 contracts/live-coaching.md `FatigueFinalizer.finish(runId)`). 008 T014가 `core/domain/fatigue`에 port를 만들면 그쪽으로 바꾼다.
 * 같은 runId로 다시 불러도 저장된 값을 돌려준다. 실패하면 종료 처리는 저장된 `tracking.fatigueEvaluation`으로 이어 간다.
 */
fun interface FatigueFinalizer {
    suspend fun finish(runId: RunId): DomainResult<FatigueEvaluation>
}

/**
 * 004 판정 확정 요청(contracts/result-values.md 6단계). `StageRepository.finalizeJudgement`에 넘길 `StageDecision`은
 * 004 `StageRuleEngine`이 스테이지 상태·사다리로 계산하는 값이라 009가 만들지 않는다.
 * 지금 004는 `JudgementApplier`가 Room `runs` 변경을 감시해 report 저장 뒤 `finalizeJudgement`를 부르므로 기본 바인딩은 아무것도 하지 않는다.
 */
fun interface StageJudgementRequest {
    suspend fun request(runId: RunId)
}
