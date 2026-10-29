package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.component.RunMapPace
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRouteCurrent
import com.learnrun.core.domain.tracking.LiveRouteGap
import com.learnrun.core.domain.tracking.LiveRouteGapKind
import com.learnrun.core.domain.tracking.LiveRouteKilometer
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.PaceState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// 017 T012: 엔진 경로를 지도 표시 모델로 바꿀 때 끊긴 구간·약한 GPS 점선·구간 색·1km 표시 규칙(data-model 2절).
class LiveRouteMapperTest {
    private val runId = Id(UUID.fromString("00000000-0000-0000-0000-000000000017"))

    private fun point(
        second: Int,
        pace: PaceState? = PaceState.IN_RANGE,
        tag: String? = null,
        weak: Boolean = false,
    ) = LiveRoutePoint(37.5 + second * 1e-5, 127.0, 5.0, second * 1_000L, pace, tag, weak)

    private fun route(
        points: List<LiveRoutePoint>,
        gaps: List<LiveRouteGap> = emptyList(),
        kilometers: List<LiveRouteKilometer> = emptyList(),
    ) = LiveRoute(runId, points, gaps, kilometers, LiveRouteCurrent(points.lastOrNull(), 45.0, LiveGpsState.AVAILABLE))

    @Test
    fun `점 사이가 정확히 10초면 잇고 10초를 넘으면 나눈다`() {
        val data = LiveRouteMapper.map(route(listOf(point(0), point(10), point(21))))

        assertEquals(listOf(2, 1), data.pieces.map { it.points.size })
    }

    @Test
    fun `닫힌·열린 신호 불량과 앱 공백에 걸친 두 점은 나누고 어떤 선으로도 잇지 않는다`() {
        val points = (0..9).map { point(it) }
        val gaps =
            listOf(
                LiveRouteGap(LiveRouteGapKind.SIGNAL_LOST, 2_500L, 2_800L),
                LiveRouteGap(LiveRouteGapKind.APP_GAP, 5_200L, 5_400L),
                LiveRouteGap(LiveRouteGapKind.SIGNAL_LOST, 8_500L, null),
            )

        val data = LiveRouteMapper.map(route(points, gaps))

        assertEquals(listOf(3, 3, 3, 1), data.pieces.map { it.points.size })
        assertEquals(points.size, data.pointCount)
        data.pieces.forEach { piece -> assertTrue(piece.spans.all { it.to < piece.points.size }) }
    }

    @Test
    fun `연속한 약한 점 사이만 점선이고 정상 점과의 경계는 실선이다`() {
        val points = listOf(point(0), point(1, weak = true), point(2, weak = true), point(3, weak = true), point(4))

        val spans =
            LiveRouteMapper
                .map(route(points))
                .pieces
                .single()
                .spans

        assertEquals(
            listOf(
                LiveRouteSpan(0, 1, RunMapPace.IN_RANGE, dashed = false),
                LiveRouteSpan(1, 3, RunMapPace.IN_RANGE, dashed = true),
                LiveRouteSpan(3, 4, RunMapPace.IN_RANGE, dashed = false),
            ),
            spans,
        )
    }

    @Test
    fun `선 색은 도착한 점의 페이스 상태이고 인터벌 구간 표시가 먼저다`() {
        val points =
            listOf(
                point(0),
                point(1, pace = PaceState.FAST),
                point(2, pace = PaceState.SLOW),
                point(3, pace = PaceState.SLOW, tag = "WARMUP:0"),
                point(4, pace = PaceState.SLOW, tag = "FAST:1"),
                point(5, pace = PaceState.FAST, tag = "RECOVERY:1"),
                point(6, pace = PaceState.FAST, tag = "COOLDOWN:0"),
                point(7, pace = PaceState.IN_RANGE, tag = "AFTER"),
            )

        val spans =
            LiveRouteMapper
                .map(route(points))
                .pieces
                .single()
                .spans

        assertEquals(
            listOf(
                RunMapPace.FAST,
                RunMapPace.SLOW,
                RunMapPace.WARMUP,
                RunMapPace.INTERVAL_FAST,
                RunMapPace.INTERVAL_EASY,
                RunMapPace.WARMUP,
                RunMapPace.IN_RANGE,
            ),
            spans.map { it.pace },
        )
    }

    @Test
    fun `목표 페이스가 없거나 복원한 점은 기본 색이다`() {
        val spans =
            LiveRouteMapper
                .map(route(listOf(point(0, pace = null), point(1, pace = null))))
                .pieces
                .single()
                .spans

        assertEquals(listOf(LiveRouteSpan(0, 1, null, dashed = false)), spans)
    }

    @Test
    fun `끝난 1km만 순서대로 옮기고 페이스가 없는 표시도 자리를 지킨다`() {
        val points = (0..5).map { point(it) }
        val kilometers = listOf(LiveRouteKilometer(1, points[2], null), LiveRouteKilometer(2, points[4], 410.0))

        val marks = LiveRouteMapper.map(route(points, kilometers = kilometers)).kilometers

        assertEquals(listOf(1, 2), marks.map { it.kilometer })
        assertEquals(listOf(null, 410.0), marks.map { it.paceSecPerKm })
        assertEquals(points[4].latitude, marks[1].at.latitude, 0.0)
    }

    @Test
    fun `경로가 없거나 점이 없으면 빈 지도, 한 점이면 선 없이 지금 위치만 있다`() {
        assertTrue(LiveRouteMapper.map(null).isEmpty)
        val empty = LiveRouteMapper.map(LiveRoute.empty(runId))
        assertTrue(empty.isEmpty)
        assertNull(empty.current)

        val one = LiveRouteMapper.map(route(listOf(point(0))))

        assertTrue(
            one.pieces
                .single()
                .spans
                .isEmpty(),
        )
        assertEquals(45.0, one.current!!.headingDegrees!!, 0.0)
    }

    @Test
    fun `변환해도 원본 경로는 그대로다`() {
        val points = listOf(point(0), point(1, weak = true), point(30))
        val original = route(points)
        val copy = original.copy(points = original.points.toList())

        LiveRouteMapper.map(original)

        assertEquals(copy, original)
    }
}
