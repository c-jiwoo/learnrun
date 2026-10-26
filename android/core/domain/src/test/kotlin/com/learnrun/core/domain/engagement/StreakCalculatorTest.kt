package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

// T030: research R4 주 판정. 이번 주는 완료 수가 빈도에 닿는 순간 늘고(FR-007), 끝난 주가 실패면 0이 된다.
class StreakCalculatorTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val week1 = LocalDate.parse("2026-10-05")
    private val week2 = week1.plusWeeks(1)
    private val week3 = week1.plusWeeks(2)
    private val week4 = week1.plusWeeks(3)

    @Test
    fun `3 3 2주는 세 번째 기록이 저장되는 즉시 1 2가 되고 셋째 주가 끝나면 0 최고 2다`() {
        val input = Input(firstWeek = week1)
        input.runs(week1, 3)
        input.runs(week2, 2)

        // 둘째 주 수요일: 첫 주가 성공해 1, 둘째 주는 아직 목표 전.
        assertEquals(1, input.evaluate(at(week2.plusDays(2))).current)

        input.runs(week2, 1)
        val afterThird = input.evaluate(at(week2.plusDays(2)))
        assertEquals(2, afterThird.current)
        assertEquals(2, afterThird.best)

        input.runs(week3, 2)
        // 셋째 주 안에서는 아직 끊기지 않는다.
        assertEquals(2, input.evaluate(at(week3.plusDays(6), 23)).current)

        val nextMonday = input.evaluate(at(week4, 0, 1))
        assertEquals(0, nextMonday.current)
        assertEquals(2, nextMonday.best)
        assertEquals(false, nextMonday.weeks.single { it.weekStart == week3 }.success)
    }

    @Test
    fun `연속 4주에서 이번 주 세 번째 run이면 바로 5이고 주가 끝나도 6이 되지 않는다`() {
        val input = Input(firstWeek = week1)
        listOf(week1, week2, week3, week4).forEach { input.runs(it, 3) }
        val week5 = week4.plusWeeks(1)
        input.runs(week5, 2)

        assertEquals(4, input.evaluate(at(week5.plusDays(1))).current)

        input.runs(week5, 1)
        val goalReached = input.evaluate(at(week5.plusDays(1)))
        assertEquals(5, goalReached.current)
        assertEquals(5, goalReached.best)
        val open = goalReached.weeks.single { it.weekStart == week5 }
        assertEquals(StreakWeekState.OPEN, open.state)
        assertEquals(true, open.success)

        assertEquals(5, input.evaluate(at(week5.plusWeeks(1), 0, 1)).current)
    }

    @Test
    fun `목표 전 이번 주는 직전 값을 유지한다`() {
        val input = Input(firstWeek = week1)
        input.runs(week1, 3)
        input.runs(week2, 1)

        val result = input.evaluate(at(week2.plusDays(3)))

        assertEquals(1, result.current)
        assertNull(result.weeks.single { it.weekStart == week2 }.success)
    }

    @Test
    fun `4주 성공 뒤 실패한 주가 끝나면 0이고 최고 4는 남는다`() {
        val input = Input(firstWeek = week1)
        listOf(week1, week2, week3, week4).forEach { input.runs(it, 3) }
        val week5 = week4.plusWeeks(1)
        input.runs(week5, 2)

        val result = input.evaluate(at(week5.plusWeeks(1), 0, 1))

        assertEquals(0, result.current)
        assertEquals(4, result.best)
    }

    @Test
    fun `저장된 최고 기록보다 줄이지 않는다`() {
        val input = Input(firstWeek = week1, previousBest = 9)
        input.runs(week1, 3)

        assertEquals(9, input.evaluate(at(week1.plusDays(3))).best)
    }

    @Test
    fun `수요일에 빈도를 3에서 4로 바꾸면 이번 주는 3 다음 주는 4다`() {
        val input = Input(firstWeek = week1)
        input.frequency[week1] = 3
        input.frequency[week2] = 4
        input.runs(week1, 3)
        input.runs(week2, 3)

        val result = input.evaluate(at(week2.plusDays(6)))

        assertEquals(3, result.weeks.single { it.weekStart == week1 }.weeklyFrequency)
        assertEquals(4, result.weeks.single { it.weekStart == week2 }.weeklyFrequency)
        assertNull(result.weeks.single { it.weekStart == week2 }.success)
        assertEquals(1, result.current)
    }

    @Test
    fun `한 번 쓴 주 빈도는 나중에 이력이 바뀌어도 그대로다`() {
        val input = Input(firstWeek = week1)
        input.runs(week1, 2)
        val first = input.evaluate(at(week1.plusDays(2)))
        input.frequency[week1] = 2

        val again = input.evaluate(at(week1.plusDays(3)), first.weeks)

        assertEquals(3, again.weeks.single().weeklyFrequency)
        assertNull(again.weeks.single().success)
    }

    @Test
    fun `앱을 3주 꺼 둔 뒤 열면 지난 주를 순서대로 판정하고 다시 돌려도 결과가 같다`() {
        val input = Input(firstWeek = week1)
        input.runs(week1, 3)
        input.runs(week2, 3)
        input.runs(week3, 3)
        val now = at(week4.plusDays(1))

        val first = input.evaluate(now)
        val second = input.evaluate(now, first.weeks)

        assertEquals(3, first.current)
        assertEquals(first.weeks, second.weeks)
        assertEquals(first.current, second.current)
        assertTrue(second.changed.isEmpty())
    }

    @Test
    fun `두 주를 건너뛰면 0이다`() {
        val input = Input(firstWeek = week1)
        input.runs(week1, 3)

        val result = input.evaluate(at(week3.plusDays(1)))

        assertEquals(0, result.current)
        assertEquals(1, result.best)
    }

    @Test
    fun `첫 사다리 적용 주 이전은 판정하지 않는다`() {
        val input = Input(firstWeek = week2)
        input.runs(week1, 3)
        input.runs(week2, 3)

        val result = input.evaluate(at(week2.plusDays(3)))

        assertEquals(listOf(week2), result.weeks.map { it.weekStart })
        assertEquals(1, result.current)
    }

    @Test
    fun `첫 주가 없으면 판정하지 않는다`() {
        val result = Input(firstWeek = null, previousBest = 2).evaluate(at(week1))

        assertEquals(0, result.current)
        assertEquals(2, result.best)
        assertTrue(result.weeks.isEmpty())
    }

    private fun at(
        date: LocalDate,
        hour: Int = 12,
        minute: Int = 0,
    ): Instant = LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant()

    /** 004가 넘긴 주별 인정 run과 빈도 이력. 도착 시각은 run이 시작된 주 안으로 둔다. */
    private inner class Input(
        val firstWeek: LocalDate?,
        val previousBest: Int = 0,
    ) {
        val completed = mutableMapOf<LocalDate, MutableList<Id>>()
        val frequency = mutableMapOf<LocalDate, Int>()
        val arrivals = mutableMapOf<Id, Instant>()

        fun runs(
            week: LocalDate,
            count: Int,
        ) {
            frequency.putIfAbsent(week, 3)
            repeat(count) {
                val id = Id(UUID.randomUUID())
                completed.getOrPut(week) { mutableListOf() } += id
                arrivals[id] = at(week.plusDays(1))
            }
        }

        fun evaluate(
            now: Instant,
            stored: List<StreakWeek> = emptyList(),
        ): StreakResult =
            StreakCalculator.evaluate(
                StreakInput(
                    weeks = stored,
                    completedByWeek = completed,
                    frequencyByWeek = frequency,
                    arrivals = arrivals,
                    firstWeek = firstWeek,
                    previousBest = previousBest,
                    now = now,
                    zone = zone,
                ),
            )
    }
}
