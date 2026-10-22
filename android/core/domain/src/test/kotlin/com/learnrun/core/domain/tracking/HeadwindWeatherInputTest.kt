package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.HeadwindDetector.Event
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

// 015 T011: 달리는 중 바뀐 바람 입력이 그 뒤에 판정하는 100m 구간부터 쓰인다.
// 판정식·100m 묶음·3분 반복 규칙은 HeadwindDetectorTest가 그대로 지킨다.
class HeadwindWeatherInputTest {
    private fun north(
        second: Long,
        meters: Double,
    ) = HeadwindDetector.Point(
        START.plusSeconds(second),
        BASE_LAT + meters / METERS_PER_DEG_LAT,
        BASE_LON,
        meters,
    )

    @Test
    fun `바람 입력을 바꾸면 그 뒤 판정하는 구간부터 새 바람으로 맞바람을 본다`() {
        val detector = HeadwindDetector(listOf(WeatherHour(START, windSpeedMps = 0.0, windDirectionDegrees = 0.0)))

        val calm = listOf(north(0, 0.0), north(20, 50.0), north(40, 100.0)).flatMap { detector.add(it) }
        detector.replaceWeather(listOf(WeatherHour(START, windSpeedMps = 6.0, windDirectionDegrees = 0.0)))
        val windy = listOf(north(60, 150.0), north(80, 200.0)).flatMap { detector.add(it) }

        assertTrue(calm.isEmpty())
        val entered = windy.filterIsInstance<Event.Entered>().single()
        assertEquals(6.0, entered.headwindMps, 0.1)
        assertEquals(START.plusSeconds(40), entered.startedAt)
    }

    @Test
    fun `날씨 없이 시작해도 바람 입력이 들어오면 판정을 시작한다`() {
        val detector = HeadwindDetector(emptyList())

        val before = detector.add(north(0, 0.0))
        detector.replaceWeather(listOf(WeatherHour(START, windSpeedMps = 6.0, windDirectionDegrees = 0.0)))
        val after = listOf(north(20, 50.0), north(40, 100.0), north(60, 150.0)).flatMap { detector.add(it) }

        assertTrue(before.isEmpty())
        assertEquals(1, after.count { it is Event.Entered })
    }

    private companion object {
        val START: Instant = Instant.parse("2026-10-22T06:00:00Z")
        const val BASE_LAT = 37.5
        const val BASE_LON = 127.0
        const val METERS_PER_DEG_LAT = 111_320.0
    }
}
