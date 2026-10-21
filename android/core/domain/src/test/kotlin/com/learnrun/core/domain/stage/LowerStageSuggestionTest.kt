package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T053·FR-014·research §10: 제안 자격만 계산하고 노출 시각 저장은 T055에서 연결한다. */
class LowerStageSuggestionTest {
    private val planner = WeeklyPlanner()
    private val seoul = ZoneId.of("Asia/Seoul")
    private val reachedAt = Instant.parse("2026-09-30T14:00:00Z")
    private val reachedWeek = LocalDate.of(2026, 9, 28)
    private val waitingWeeks = StageRuleConfig.DEFAULT.lowerStageSuggestionWeeks.toLong()
    private val eligibleWeek = reachedWeek.plusWeeks(waitingWeeks)
    private val boundary = eligibleWeek.atStartOfDay(seoul).toInstant()
    private val sample =
        SampleRunGenerator.generate(
            scenario = SampleScenario.STAGE_WEEK_3X_FRESH,
            seed = 53,
            clock = FixedClock(reachedAt, seoul),
            owner = Id(UUID(0, 53)),
        )
    private val state = requireNotNull(sample.stageState).copy(reachedAt = reachedAt)
    private val firstGuide = sample.weeklyRunGuides.single()

    @Test
    fun `도달 주부터 세 주가 지나기 전에는 제안하지 않고 네 번째 주 이후에는 제안한다`() {
        assertEquals(3L, waitingWeeks)
        for (weekOffset in 0L until waitingWeeks) {
            val now =
                reachedWeek
                    .plusWeeks(weekOffset)
                    .plusDays(6)
                    .atTime(23, 59)
                    .atZone(seoul)
                    .toInstant()

            assertFalse(planner.shouldSuggestLowerStage(state, guide(now), FixedClock(now, seoul)), "weekOffset=$weekOffset")
        }
        for (weekOffset in listOf(waitingWeeks, waitingWeeks + 1, waitingWeeks + 10)) {
            val now = reachedWeek.plusWeeks(weekOffset).atStartOfDay(seoul).toInstant()

            assertTrue(planner.shouldSuggestLowerStage(state, guide(now), FixedClock(now, seoul)), "weekOffset=$weekOffset")
        }
    }

    @Test
    fun `일요일 마지막 순간에는 제안하지 않고 월요일 0시부터 제안한다`() {
        val sunday = boundary.minusNanos(1)

        assertFalse(planner.shouldSuggestLowerStage(state, guide(sunday), FixedClock(sunday, seoul)))
        assertTrue(planner.shouldSuggestLowerStage(state, guide(boundary), FixedClock(boundary, seoul)))
        assertTrue(planner.shouldSuggestLowerStage(state, guide(boundary), FixedClock(boundary.plusNanos(1), seoul)))
    }

    @Test
    fun `도달 시각부터 21일이 지나지 않았어도 도달 주 기준 네 번째 주면 제안한다`() {
        val sundayReachedAt =
            boundary
                .atZone(seoul)
                .toLocalDate()
                .minusWeeks(waitingWeeks)
                .plusDays(6)
                .atTime(23, 59)
                .atZone(seoul)
                .toInstant()
        val sundayState = state.copy(reachedAt = sundayReachedAt)

        assertTrue(Duration.between(sundayReachedAt, boundary) < Duration.ofDays(21))
        assertTrue(planner.shouldSuggestLowerStage(sundayState, guide(boundary), FixedClock(boundary, seoul)))
    }

    @ParameterizedTest
    @CsvSource("1, 1", "31, 31", "31, 32")
    fun `교체 후 이어진 번호도 현재 사다리 첫 단계보다 높을 때만 제안한다`(
        firstStage: Int,
        currentStage: Int,
    ) {
        val continuedState = state.copy(firstStageNumber = firstStage, currentStageNumber = currentStage)

        assertEquals(
            currentStage > firstStage,
            planner.shouldSuggestLowerStage(continuedState, guide(boundary), FixedClock(boundary, seoul)),
        )
        assertEquals(currentStage, continuedState.currentStageNumber)
    }

    @Test
    fun `이번 주에 노출한 제안은 다시 보이지 않고 다음 주 새 안내에서는 다시 제안할 수 있다`() {
        val clock = FixedClock(boundary, seoul)
        val fresh = guide(boundary)

        assertTrue(planner.shouldSuggestLowerStage(state, fresh, clock))
        val marked = fresh.copy(lowerStageSuggestedAt = clock.now())
        assertFalse(planner.shouldSuggestLowerStage(state, marked, clock))
        clock.advance(Duration.ofDays(2))
        assertFalse(planner.shouldSuggestLowerStage(state, marked, clock))

        val nextMonday = eligibleWeek.plusWeeks(1).atStartOfDay(seoul).toInstant()
        val nextGuide = guide(nextMonday)
        assertTrue(planner.shouldSuggestLowerStage(state, nextGuide, FixedClock(nextMonday, seoul)))
        assertEquals(boundary, marked.lowerStageSuggestedAt)
    }

    @Test
    fun `안내의 사용자나 주가 현재 평가와 다르면 제안하지 않는다`() {
        val valid = guide(boundary)
        val clock = FixedClock(boundary, seoul)
        val mismatches =
            listOf(
                valid.copy(userId = Id(UUID(0, 999))),
                valid.copy(weekStart = eligibleWeek.minusWeeks(1)),
                valid.copy(weekStart = eligibleWeek.plusWeeks(1)),
            )

        assertTrue(planner.shouldSuggestLowerStage(state, valid, clock))
        for (mismatch in mismatches) {
            assertFalse(planner.shouldSuggestLowerStage(state, mismatch, clock), mismatch.toString())
        }
    }

    @Test
    fun `미래의 도달 시각은 같은 주이거나 다음 주여도 제안하지 않는다`() {
        for (future in listOf(boundary.plusNanos(1), boundary.plus(Duration.ofDays(7)))) {
            val futureState = state.copy(reachedAt = future)

            assertFalse(planner.shouldSuggestLowerStage(futureState, guide(boundary), FixedClock(boundary, seoul)))
        }
    }

    @Test
    fun `승급으로 도달 시각이 갱신되면 새 도달 주부터 다시 세 주를 기다린다`() {
        val clock = FixedClock(boundary, seoul)
        assertTrue(planner.shouldSuggestLowerStage(state, guide(boundary), clock))

        val promoted = state.copy(currentStageNumber = state.currentStageNumber + 1, reachedAt = boundary)
        assertFalse(planner.shouldSuggestLowerStage(promoted, guide(boundary), clock))
        val nextBoundary = eligibleWeek.plusWeeks(waitingWeeks).atStartOfDay(seoul).toInstant()
        val before = nextBoundary.minusNanos(1)
        assertFalse(planner.shouldSuggestLowerStage(promoted, guide(before), FixedClock(before, seoul)))
        assertTrue(planner.shouldSuggestLowerStage(promoted, guide(nextBoundary), FixedClock(nextBoundary, seoul)))
    }

    @ParameterizedTest
    @CsvSource(
        "2026-02-22T20:00:00Z, 2026-03-09T07:00:00Z, 2026-02-16, 2026-03-09",
        "2026-10-18T19:00:00Z, 2026-11-02T08:00:00Z, 2026-10-12, 2026-11-02",
    )
    fun `서머타임 시작과 종료를 지나도 현지 월요일 경계로 판단한다`(
        reached: String,
        monday: String,
        expectedReachedWeek: String,
        expectedEligibleWeek: String,
    ) {
        val zone = ZoneId.of("America/Los_Angeles")
        val localBoundary = Instant.parse(monday)
        val dstState = state.copy(reachedAt = Instant.parse(reached))
        val before = localBoundary.minusNanos(1)

        assertEquals(LocalDate.parse(expectedReachedWeek), WeekCalendar.weekOf(dstState.reachedAt, zone))
        assertEquals(LocalDate.parse(expectedEligibleWeek), WeekCalendar.weekOf(localBoundary, zone))
        assertFalse(planner.shouldSuggestLowerStage(dstState, guide(before, zone), FixedClock(before, zone)))
        assertTrue(planner.shouldSuggestLowerStage(dstState, guide(localBoundary, zone), FixedClock(localBoundary, zone)))
    }

    @Test
    fun `연도를 넘어도 도달 주부터 지난 주 수를 계산한다`() {
        val yearState = state.copy(reachedAt = Instant.parse("2026-12-27T14:59:00Z"))
        val january = Instant.parse("2027-01-10T15:00:00Z")
        val before = january.minusNanos(1)

        assertEquals(LocalDate.of(2026, 12, 21), WeekCalendar.weekOf(yearState.reachedAt, seoul))
        assertEquals(LocalDate.of(2027, 1, 11), WeekCalendar.weekOf(january, seoul))
        assertFalse(planner.shouldSuggestLowerStage(yearState, guide(before), FixedClock(before, seoul)))
        assertTrue(planner.shouldSuggestLowerStage(yearState, guide(january), FixedClock(january, seoul)))
    }

    @Test
    fun `주간 안내에 저장된 시간대 대신 시계의 현재 시간대로 도달 주를 계산한다`() {
        val now = Instant.parse("2026-10-19T15:30:00Z")
        val zoneState = state.copy(reachedAt = Instant.parse("2026-09-27T15:30:00Z"))
        val savedGuide = guide(now).copy(zoneId = ZoneId.of("UTC"))
        val clock = FixedClock(now, seoul)

        // 현재 주는 같지만 도달 시각은 서울에서 월요일, UTC에서는 일요일이다.
        assertEquals(eligibleWeek, WeekCalendar.weekOf(now, clock.zoneId()))
        assertEquals(reachedWeek, WeekCalendar.weekOf(zoneState.reachedAt, seoul))
        assertTrue(planner.shouldSuggestLowerStage(zoneState, savedGuide, clock))
        clock.moveTo(ZoneId.of("UTC"))
        assertTrue(planner.shouldSuggestLowerStage(zoneState, savedGuide, clock))

        val earlier = Instant.parse("2026-10-12T15:30:00Z")
        val earlierGuide = guide(earlier).copy(zoneId = ZoneId.of("UTC"))
        assertFalse(planner.shouldSuggestLowerStage(zoneState, earlierGuide, FixedClock(earlier, seoul)))
        assertTrue(planner.shouldSuggestLowerStage(zoneState, earlierGuide, FixedClock(earlier, ZoneId.of("UTC"))))
    }

    @Test
    fun `시간대 변경으로 현재 주가 달라지면 새 주에 맞는 안내만 제안에 쓴다`() {
        val now = boundary.plusSeconds(1800)
        val clock = FixedClock(now, seoul)
        val savedGuide = guide(now)

        assertTrue(planner.shouldSuggestLowerStage(state, savedGuide, clock))
        clock.moveTo(ZoneId.of("America/Los_Angeles"))
        assertEquals(eligibleWeek.minusWeeks(1), WeekCalendar.weekOf(now, clock.zoneId()))
        assertFalse(planner.shouldSuggestLowerStage(state, savedGuide, clock))
    }

    @Test
    fun `제안 자격 조회는 상태와 안내와 시계를 바꾸지 않고 반복해도 같은 결과를 낸다`() {
        val runIds = mutableSetOf(Id(UUID(0, 101)), Id(UUID(0, 102)))
        val savedGuide = guide(boundary).copy(recognizedRunIds = runIds)
        val originalGuide = savedGuide.copy(recognizedRunIds = runIds.toSet(), slotKinds = savedGuide.slotKinds.toList())
        val originalState = state.copy()
        val clock = FixedClock(boundary, seoul)

        repeat(2) {
            assertTrue(planner.shouldSuggestLowerStage(state, savedGuide, clock))
            assertEquals(originalState, state)
            assertEquals(originalGuide, savedGuide)
            assertEquals(boundary, clock.now())
            assertEquals(seoul, clock.zoneId())
        }
    }

    private fun guide(
        now: Instant,
        zone: ZoneId = seoul,
    ): WeeklyRunGuide =
        firstGuide.copy(
            weekStart = WeekCalendar.weekOf(now, zone),
            zoneId = zone,
            recognizedRunIds = emptySet(),
            lowerStageSuggestedAt = null,
            createdAt = now,
            updatedAt = now,
        )
}
