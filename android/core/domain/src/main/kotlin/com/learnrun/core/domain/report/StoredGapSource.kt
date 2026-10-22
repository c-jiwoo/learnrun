package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.GapSource

/**
 * 종료 처리가 GAP 묶음(001 `supplementTracking(Gap)`)으로 저장한 고도 출처. report가 아직 없어도 읽는다.
 * 앞선 종료 처리가 GAP만 쓰고 멈췄을 때 저장된 `gapSplits`와 같은 출처로 이어 가려고 쓴다. 저장된 값이 없으면 null이다.
 */
fun interface StoredGapSource {
    suspend fun read(runId: RunId): DomainResult<GapSource?>
}
