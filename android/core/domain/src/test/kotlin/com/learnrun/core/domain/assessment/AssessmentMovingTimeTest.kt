package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

/** 실시간 목표 판정과 측정 결과 계산이 같은 제외 구간을 사용한다. */
class AssessmentMovingTimeTest {
    private val start = Instant.parse("2026-10-25T00:00:00Z")

    private fun at(ms: Long) = start.plusMillis(ms)

    private fun segment(
        kind: TrackSegmentKind,
        from: Long,
        to: Long?,
    ) = TrackSegment(0, kind, at(from), to?.let(::at), null, null, false)

    @Test fun `재개 확정이 늦어도 실제 재개 시각까지만 멈춤으로 뺀다`() {
        val stops = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 5_000, 8_000))
        assertEquals(7_000, MeasurementCalculator.movingMs(start, at(10_000), stops, emptyList()))
    }

    @Test fun `멈춤 일시정지 공백이 겹쳐도 한 번만 제외한다`() {
        val segments = listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 5_000, 8_000), segment(TrackSegmentKind.APP_GAP, 8_000, 10_000))
        val pauses = listOf(Pause(at(7_000), at(9_000), PauseKind.MANUAL))
        assertEquals(7_000, MeasurementCalculator.movingMs(start, at(12_000), segments, pauses))
    }

    @Test fun `진행 중인 멈춤과 복구 전에 저장된 구간도 반영한다`() {
        assertEquals(
            5_000,
            MeasurementCalculator.movingMs(
                start,
                at(10_000),
                listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 5_000, null)),
                emptyList(),
            ),
        )
        assertEquals(
            12_000,
            MeasurementCalculator.movingMs(
                start,
                at(20_000),
                listOf(segment(TrackSegmentKind.STOPPED_EXCLUDED, 5_000, 8_000), segment(TrackSegmentKind.APP_GAP, 10_000, 15_000)),
                emptyList(),
            ),
        )
    }
}
