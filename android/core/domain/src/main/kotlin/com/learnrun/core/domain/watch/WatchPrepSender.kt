package com.learnrun.core.domain.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.tracking.RunStartRequest

/**
 * 005가 WATCH 달리기 준비값을 워치에 넘기는 port(013 contracts/watch-prerun.md 2절).
 *
 * 호출 전 조건(005 책임):
 * - [request]는 005가 최종 조립한 006 시작 요청이고 `request.start.mode == WATCH`다.
 * - [snapshot]은 `StageRepository.prepareStart(request.start)`로 얻은 값이다.
 * - 005가 `runId`를 한 번 발급해 `request.start.runId`와 `snapshot.runId`에 같은 값으로 넣는다.
 * - 첫 측정·재측정·인터벌은 WATCH로 보내지 않는다(007 인터벌 금지 포함).
 *
 * 013은 위 조건이 깨진 요청을 고쳐서 보내지 않는다. `runId`·snapshot을 새로 만들거나 날짜·소속 주를 다시 계산하지 않고,
 * 같은 `runId`를 워치 보관 기록과 이후 001 저장에 그대로 쓴다. 날짜는 별도 인자로 받지 않고
 * `snapshot.localDate`·`zoneId`·`belongingWeek`를 기준으로 한다.
 *
 * 결과:
 * - Success: 워치가 준비값을 넘겨받아 보관했다. 달리기가 시작됐다는 뜻은 아니다.
 * - Failure(Validation): 조건 위반이라 보내지 않았다. `runId` 누락은 REQUIRED, 두 `runId` 불일치·
 *   워치 시작일과 snapshot 날짜 불일치는 MISMATCH, WATCH가 아닌 방식·종류는 NOT_ALLOWED다.
 *   검증 규칙은 [WatchPrepEnvelope]에 있다.
 * - 그 밖의 Failure: 워치가 없거나 응답하지 않았다. 005는 draft를 유지하고 기본 달리기 방식을 바꾸지 않는다.
 */
interface WatchPrepSender {
    suspend fun send(
        request: RunStartRequest,
        snapshot: RunStartSnapshot,
    ): DomainResult<Unit>
}
