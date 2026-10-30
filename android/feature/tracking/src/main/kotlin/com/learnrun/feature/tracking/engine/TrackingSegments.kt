package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.TrackSegment

/**
 * 늦게 감지한 GPS 끊김·맞바람도 실제 시작 시각 순으로 저장한다. 엔진 내부의 발견 순서는 바꾸지 않는다.
 * 반드시 전체 구간 snapshot에 적용한다. 기존 seq 집합을 재사용해야 seq 기반 중간 저장 병합에 옛 구간이 남지 않는다.
 * 시작 시각이 같으면 기존 seq 순서를 유지하며, 시각·종류·판정 내용은 바꾸지 않는다.
 */
internal fun List<TrackSegment>.inStorageOrder(): List<TrackSegment> {
    val sequenceNumbers = map { it.seq }.sorted()
    return sortedWith(compareBy<TrackSegment> { it.startedAt }.thenBy { it.seq })
        .mapIndexed { index, segment -> segment.copy(seq = sequenceNumbers[index]) }
}
