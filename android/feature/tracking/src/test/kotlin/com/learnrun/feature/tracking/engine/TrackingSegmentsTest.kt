package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

/** 저장 순서 보정은 번호 집합과 구간 내용을 보존하고, 반복 적용해도 결과가 같아야 한다. */
class TrackingSegmentsTest {
    @Test
    fun `번호에 빈 곳이 있어도 기존 번호 집합과 구간 내용을 보존한다`() {
        val start = Instant.parse("2026-10-30T00:00:00Z")
        val stopped = TrackSegment(3, TrackSegmentKind.STOPPED_EXCLUDED, start.plusSeconds(1), null, null, null, false)
        val lost = TrackSegment(7, TrackSegmentKind.SIGNAL_LOST, start, start.plusSeconds(5), null, null, false)
        val input = listOf(stopped, lost)

        val ordered = input.inStorageOrder()

        assertEquals(listOf(lost.copy(seq = 3), stopped.copy(seq = 7)), ordered)
        assertEquals(listOf(stopped, lost), input)
        assertEquals(ordered, ordered.inStorageOrder())
    }

    @Test
    fun `시작 시각이 같으면 기존 번호 순서를 유지한다`() {
        val start = Instant.parse("2026-10-30T00:00:00Z")
        val wind = TrackSegment(1, TrackSegmentKind.HEADWIND, start, null, 90.0, 5.0, true)
        val lost = TrackSegment(0, TrackSegmentKind.SIGNAL_LOST, start, null, null, null, false)

        assertEquals(listOf(lost, wind), listOf(wind, lost).inStorageOrder())
        assertEquals(emptyList<TrackSegment>(), emptyList<TrackSegment>().inStorageOrder())
    }
}
