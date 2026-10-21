package com.learnrun.feature.interval.run

import com.learnrun.core.domain.interval.ActiveSegment
import com.learnrun.core.domain.interval.IntervalSegmentsReader
import com.learnrun.core.domain.interval.IntervalView
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * [IntervalSegmentsReader] 구현(contracts/interval-result.md). 006 `RunSessionReader.snapshot`의 `policyView`가
 * [IntervalView]일 때 그 구간을 [ActiveSegment]로 내보내고, 구간이 바뀔 때만 값이 바뀐다.
 * 1초마다 바뀌는 남은 시간은 보지 않는다. 인터벌이 아니거나 쿨다운이 끝났거나 달리기가 없으면 null이다.
 */
class IntervalSegmentsTracker(
    reader: RunSessionReader,
    scope: CoroutineScope,
) : IntervalSegmentsReader {
    override val current: StateFlow<ActiveSegment?> =
        reader.snapshot
            .map { activeOf(it) }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, activeOf(reader.snapshot.value))

    companion object {
        fun activeOf(snapshot: RunSessionSnapshot?): ActiveSegment? {
            val view = snapshot?.policyView as? IntervalView ?: return null
            return ActiveSegment(
                index = view.segmentIndex,
                kind = view.kind,
                startedAt = view.segmentStartedAt,
                targetPace = view.targetPace,
            )
        }
    }
}
