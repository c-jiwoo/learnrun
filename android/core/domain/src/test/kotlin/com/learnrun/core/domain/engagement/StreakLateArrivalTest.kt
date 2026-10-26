package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

// T031: 소속 주가 끝나고 7일 안에 도착한 run은 그 주를 다시 판정하고, 지나서 오면 판정하지 않는다(FR-024, research R5).
class StreakLateArrivalTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val lastWeek = LocalDate.parse("2026-10-12")
    private val thisWeek = lastWeek.plusWeeks(1)
    private val nextWeek = thisWeek.plusWeeks(1)

    @Test
    fun `일요일 워치 run이 3일 뒤 도착하면 지난주가 성공으로 바뀌고 연속이 돌아온다`() {
        val runs = twoRecognized()
        val beforeArrival = evaluate(runs, at(thisWeek.plusDays(1)))
        assertEquals(false, beforeArrival.week(lastWeek).success)
        assertEquals(0, beforeArrival.current)

        val late = Id(UUID.randomUUID())
        runs.completed.getValue(lastWeek) += late
        runs.arrivals[late] = at(thisWeek.plusDays(2))

        val after = evaluate(runs, at(thisWeek.plusDays(2)), beforeArrival.weeks)
        assertEquals(true, after.week(lastWeek).success)
        assertEquals(StreakWeekState.EVALUATED, after.week(lastWeek).state)
        assertEquals(1, after.current)
    }

    @Test
    fun `8일 뒤 도착하면 FINAL 주를 바꾸지 않는다`() {
        val runs = twoRecognized()
        val closed = evaluate(runs, at(nextWeek.plusDays(1)))
        assertEquals(StreakWeekState.FINAL, closed.week(lastWeek).state)

        val late = Id(UUID.randomUUID())
        runs.completed.getValue(lastWeek) += late
        runs.arrivals[late] = at(nextWeek.plusDays(1))

        val after = evaluate(runs, at(nextWeek.plusDays(1)), closed.weeks)
        assertEquals(false, after.week(lastWeek).success)
        assertEquals(2, after.week(lastWeek).completedCount)
    }

    @Test
    fun `앱을 늦게 열어도 7일이 지나 도착한 run은 세지 않는다`() {
        val runs = twoRecognized()
        val late = Id(UUID.randomUUID())
        runs.completed.getValue(lastWeek) += late
        runs.arrivals[late] = at(nextWeek.plusDays(1))

        // 판정을 처음 하는 시점이 늦어도 도착 시각으로 거른다.
        val result = evaluate(runs, at(nextWeek.plusDays(2)))
        assertEquals(false, result.week(lastWeek).success)
        assertEquals(2, result.week(lastWeek).completedCount)
    }

    @Test
    fun `일요일 23시 50분에 시작해 월요일에 끝난 run은 시작한 주에 든다`() {
        val sundayNight = LocalDateTime.of(thisWeek.minusDays(1), LocalTime.of(23, 50)).atZone(zone).toInstant()
        assertEquals(lastWeek, RunCalendar.placementOf(sundayNight, zone).belongingWeek)
    }

    @Test
    fun `시간대가 바뀌어도 저장된 주의 마감 시각과 시간대는 그대로다`() {
        val runs = twoRecognized()
        val seoul = evaluate(runs, at(thisWeek.plusDays(1)))

        val moved = StreakCalculator.evaluate(input(runs, at(thisWeek.plusDays(1)), seoul.weeks, ZoneId.of("America/New_York")))

        assertEquals(seoul.week(lastWeek).closesAt, moved.week(lastWeek).closesAt)
        assertEquals(zone, moved.week(lastWeek).zoneId)
    }

    @Test
    fun `서버에 아직 없는 run도 기기 기록으로 센다`() {
        val runs = twoRecognized()
        val offline = Id(UUID.randomUUID())
        runs.completed.getValue(lastWeek) += offline
        runs.arrivals[offline] = at(lastWeek.plusDays(6))

        assertEquals(true, evaluate(runs, at(thisWeek.plusDays(1))).week(lastWeek).success)
    }

    private fun twoRecognized(): Runs {
        val runs = Runs()
        runs.frequency[lastWeek] = 3
        runs.frequency[thisWeek] = 3
        runs.frequency[nextWeek] = 3
        repeat(2) {
            val id = Id(UUID.randomUUID())
            runs.completed.getOrPut(lastWeek) { mutableListOf() } += id
            runs.arrivals[id] = at(lastWeek.plusDays(1))
        }
        return runs
    }

    private fun evaluate(
        runs: Runs,
        now: Instant,
        stored: List<StreakWeek> = emptyList(),
    ) = StreakCalculator.evaluate(input(runs, now, stored, zone))

    private fun input(
        runs: Runs,
        now: Instant,
        stored: List<StreakWeek>,
        zone: ZoneId,
    ) = StreakInput(stored, runs.completed, runs.frequency, runs.arrivals, lastWeek, 0, now, zone)

    private fun StreakResult.week(start: LocalDate) = weeks.single { it.weekStart == start }

    private fun at(date: LocalDate): Instant = LocalDateTime.of(date, LocalTime.NOON).atZone(zone).toInstant()

    private class Runs {
        val completed = mutableMapOf<LocalDate, MutableList<Id>>()
        val frequency = mutableMapOf<LocalDate, Int>()
        val arrivals = mutableMapOf<Id, Instant>()
    }
}
