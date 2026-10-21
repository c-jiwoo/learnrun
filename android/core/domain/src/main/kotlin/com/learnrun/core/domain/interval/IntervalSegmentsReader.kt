package com.learnrun.core.domain.interval

import kotlinx.coroutines.flow.StateFlow

/**
 * 달리는 중 지금 구간(contracts/interval-result.md). 008이 같은 종류 구간끼리 비교하려고 구독한다.
 * [ActiveSegment.index]는 plan.segments 순번이다. 구간이 바뀔 때만 갱신하고, 인터벌 달리기가 아니거나 쿨다운이 끝났으면 null이다.
 * 구현은 feature/interval `IntervalSegmentsTracker`(006 `RunSessionReader.snapshot`의 [IntervalView]로 갱신)다.
 */
interface IntervalSegmentsReader {
    val current: StateFlow<ActiveSegment?>
}
