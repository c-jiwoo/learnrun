package com.learnrun.core.simulator.course

import com.learnrun.core.simulator.scenario.CoursePoint
import com.learnrun.core.simulator.scenario.CourseSection
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.VirtualCourse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T022: 거리 → 위치·고도 보간, 반열림 구간, 반복 코스의 끝·시작 연결, 마지막 바퀴 끝에서 STOP.
class CourseTrackTest {
    private val straight =
        listOf(
            CoursePoint(37.5, 127.00, 10.0),
            CoursePoint(37.5, 127.01, 20.0),
            CoursePoint(37.5, 127.02, 20.0),
        )

    // 첫 점과 끝 점이 같은 사각 폐경로.
    private val loop =
        listOf(
            CoursePoint(37.5, 127.000, 0.0),
            CoursePoint(37.5, 127.001, 0.0),
            CoursePoint(37.501, 127.001, 0.0),
            CoursePoint(37.501, 127.000, 0.0),
            CoursePoint(37.5, 127.000, 0.0),
        )

    private fun section(
        id: String,
        from: Double,
        to: Double,
        fromAltitude: Double = 0.0,
        toAltitude: Double = 0.0,
        wind: Double = 0.0,
    ) = CourseSection(id, from, to, fromAltitude, toAltitude, 90.0, wind, 0.0, false)

    private fun course(
        points: List<CoursePoint>,
        repeat: Int = 1,
        sections: List<CourseSection> = emptyList(),
    ) = VirtualCourse("c", 1, "c", points, ScenarioParser.lapDistanceMeters(points), repeat, sections)

    @Test
    fun `거리를 점 사이 위치와 경로 고도로 보간한다`() {
        val track = CourseTrack(course(straight))
        val firstLeg = track.lapMeters / 2

        val start = track.positionAt(0.0)
        val quarter = track.positionAt(firstLeg / 2)
        val middle = track.positionAt(firstLeg)

        assertEquals(127.00, start.lon, 1e-12)
        assertEquals(127.005, quarter.lon, 1e-9)
        assertEquals(15.0, quarter.altitudeMeters, 1e-6)
        assertEquals(127.01, middle.lon, 1e-9)
        assertEquals(20.0, middle.altitudeMeters, 1e-6)
        assertEquals(90.0, quarter.bearingDegrees, 0.01)
        assertFalse(middle.finished)
    }

    @Test
    fun `구간은 시작을 포함하고 끝을 빼며 한 바퀴 끝점만 마지막 구간에 넣는다`() {
        val lap = ScenarioParser.lapDistanceMeters(straight)
        val track = CourseTrack(course(straight, sections = listOf(section("a", 0.0, 500.0), section("b", 500.0, lap, wind = 4.0))))

        assertEquals("a", track.sectionAt(0.0)?.sectionId)
        assertEquals("a", track.sectionAt(499.999)?.sectionId)
        assertEquals("b", track.sectionAt(500.0)?.sectionId)
        assertEquals("b", track.sectionAt(lap)?.sectionId)
        assertEquals(4.0, track.positionAt(lap).section?.windMps)
    }

    @Test
    fun `구간이 없는 곳은 설정 없음이고 구간 안 고도는 구간 끝값 사이로 보간한다`() {
        val track = CourseTrack(course(straight, sections = listOf(section("hill", 100.0, 300.0, fromAltitude = 50.0, toAltitude = 70.0))))

        assertNull(track.sectionAt(50.0))
        assertNull(track.sectionAt(300.0))
        assertEquals(60.0, track.positionAt(200.0).altitudeMeters, 1e-9)
        // 구간 밖은 경로 고도를 쓴다.
        assertEquals(10.0, track.positionAt(0.0).altitudeMeters, 1e-9)
    }

    @Test
    fun `반복 코스는 한 바퀴 끝에서 다음 바퀴 시작으로 순간이동 없이 이어진다`() {
        val track = CourseTrack(course(loop, repeat = 3))
        val lap = track.lapMeters

        val beforeEnd = track.positionAt(lap - 0.001)
        val boundary = track.positionAt(lap)
        val afterStart = track.positionAt(lap + 0.001)

        assertEquals(0, beforeEnd.lap)
        assertEquals(1, boundary.lap)
        assertEquals(0.0, boundary.lapDistanceMeters, 1e-9)
        assertEquals(1, afterStart.lap)
        // 바퀴 경계 양쪽 위치가 거의 같다.
        assertEquals(beforeEnd.lat, afterStart.lat, 1e-7)
        assertEquals(beforeEnd.lon, afterStart.lon, 1e-7)
        assertEquals(lap * 3, track.totalMeters, 1e-9)
    }

    @Test
    fun `마지막 바퀴 끝에 닿으면 그 자리에서 STOP이다`() {
        val track = CourseTrack(course(loop, repeat = 2))

        val atEnd = track.positionAt(track.totalMeters)
        val beyond = track.positionAt(track.totalMeters + 500.0)

        assertTrue(atEnd.finished)
        assertTrue(beyond.finished)
        assertEquals(1, beyond.lap)
        assertEquals(loop.last().lat, beyond.lat, 1e-12)
        assertEquals(loop.last().lon, beyond.lon, 1e-12)
        assertFalse(track.positionAt(track.totalMeters - 1.0).finished)
    }

    @Test
    fun `같은 점이 이어진 길이 0 구간은 건너뛴다`() {
        val withDuplicate = listOf(straight[0], straight[0], straight[1])
        val track = CourseTrack(course(withDuplicate))

        assertEquals(127.005, track.positionAt(track.lapMeters / 2).lon, 1e-9)
    }
}
