package com.learnrun.core.simulator.course

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T068: 기본 코스 3종은 검증을 통과하고 이름대로의 거리·고도·반복을 가진다. 오차·끊김·바람 구간은 없다.
class CourseResourcesTest {
    private fun load(name: String) = (CourseResources.load(name) as CourseValidation.Valid).course

    @Test
    fun `400m 트랙은 한 바퀴 400m 폐경로를 반복한다`() {
        val track = load("track-400m")

        assertEquals(400.0, track.totalDistanceMeters, 2.0)
        assertTrue(track.repeatCount > 1)
        assertEquals(track.points.first().lat to track.points.first().lon, track.points.last().lat to track.points.last().lon)
    }

    @Test
    fun `5km 평지는 고도가 일정한 5km 편도다`() {
        val flat = load("flat-5k")

        assertEquals(5_000.0, flat.totalDistanceMeters, 5.0)
        assertEquals(1, flat.repeatCount)
        assertEquals(
            1,
            flat.points
                .map { it.altitudeMeters }
                .distinct()
                .size,
        )
    }

    @Test
    fun `언덕 코스는 오르막과 내리막이 있다`() {
        val hill = load("hill")
        val altitudes = hill.points.map { it.altitudeMeters }

        assertEquals(30.0, altitudes.max() - altitudes.min(), 0.01)
        assertTrue(hill.repeatCount >= 2)
    }

    @Test
    fun `기본 코스에는 구간 설정이 없다`() {
        CourseResources.NAMES.forEach { name ->
            val result = CourseResources.load(name)
            assertTrue(result is CourseValidation.Valid && result.course.sections.isEmpty() && result.warnings.isEmpty(), name)
        }
    }
}
