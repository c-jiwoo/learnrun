package com.learnrun.core.designsystem.route

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 경로 페이스 색. 점 시각으로 받은 상태가 바뀌는 자리에서 선을 나눈다.
class RoutePaceSectionsTest {
    // 위도 0.001도 ≈ 111m. 1초 간격으로 북쪽으로 곧게 달린 점들.
    private fun samples(count: Int) =
        (0 until count).map {
            RouteSample(
                latitude = 37.5 + it * 0.001,
                longitude = 127.0,
                atEpochMs =
                    it * 1_000L,
            )
        }

    @Test
    fun `상태가 바뀌는 점에서 색 선이 나뉘고 이웃 선은 경계 점을 같이 쓴다`() {
        // 0~4초 범위 안, 5~9초 느림, 10초부터 빠름.
        val route =
            RouteMapData.from(samples(15), toneAt = { at ->
                when {
                    at < 5_000 -> RoutePaceTone.IN_RANGE
                    at < 10_000 -> RoutePaceTone.SLOW
                    else -> RoutePaceTone.FAST
                }
            })

        assertEquals(listOf(RoutePaceTone.IN_RANGE, RoutePaceTone.SLOW, RoutePaceTone.FAST), route.sections.map { it.tone })
        assertEquals(route.sections[0].points.last(), route.sections[1].points.first())
        assertEquals(
            route.start,
            route.sections
                .first()
                .points
                .first(),
        )
        assertEquals(
            route.end,
            route.sections
                .last()
                .points
                .last(),
        )
        assertEquals(route.pointCount + 2, route.sections.sumOf { it.points.size })
    }

    @Test
    fun `끊긴 구간을 넘어 색 선을 잇지 않는다`() {
        val points = samples(5) + samples(5).map { it.copy(latitude = it.latitude + 0.01, atEpochMs = it.atEpochMs + 60_000) }
        val route = RouteMapData.from(points, toneAt = { RoutePaceTone.SLOW })

        assertEquals(2, route.pieces.size)
        assertEquals(2, route.sections.size)
        assertTrue(route.sections.all { it.tone == RoutePaceTone.SLOW })
    }

    @Test
    fun `모든 점이 기본 색이면 색 선을 두지 않는다`() {
        assertTrue(RouteMapData.from(samples(5), toneAt = { RoutePaceTone.NONE }).sections.isEmpty())
        assertTrue(RouteMapData.from(samples(5)).sections.isEmpty())
    }
}
