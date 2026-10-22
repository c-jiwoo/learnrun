package com.learnrun.core.fixtures.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchPrepSender

/**
 * 005 테스트용 [WatchPrepSender]. 모든 호출을 [calls]에 순서대로 남긴다.
 * 계약 위반(runId 누락·불일치, WATCH 아닌 방식·종류)은 실제 구현처럼 [WatchPrepEnvelope] 검증으로 먼저 막고,
 * 통과한 호출은 [enqueueResult]로 정한 결과를 하나씩 돌려준다. 정한 결과가 없으면 성공이다.
 * 지연·연결·직렬화·재시도는 흉내 내지 않는다.
 */
class FakeWatchPrepSender(
    private val clock: Clock,
) : WatchPrepSender {
    private val recorded = mutableListOf<WatchPrep>()
    private val results = ArrayDeque<DomainResult<Unit>>()

    val calls: List<WatchPrep> get() = recorded.toList()

    fun enqueueResult(result: DomainResult<Unit>) {
        results.addLast(result)
    }

    override suspend fun send(
        request: RunStartRequest,
        snapshot: RunStartSnapshot,
    ): DomainResult<Unit> {
        recorded += WatchPrep(request, snapshot)
        val envelope = WatchPrepEnvelope.of(request, snapshot, clock.now())
        if (envelope is DomainResult.Failure) return envelope
        return results.removeFirstOrNull() ?: DomainResult.Success(Unit)
    }
}
