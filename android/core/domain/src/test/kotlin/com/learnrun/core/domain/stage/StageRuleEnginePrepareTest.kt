package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T024, FR-005·FR-027: 주간 평가만 다룬다. 예약 적용은 Phase 8에서 검사한다. */
class StageRuleEnginePrepareTest {
    private val engine = StageRuleEngineImpl()
    private val seoul = ZoneId.of("Asia/Seoul")
    private val losAngeles = ZoneId.of("America/Los_Angeles")
    private val monday = LocalDate.of(2026, 10, 19)
    private val boundary = Instant.parse("2026-10-18T15:00:00Z")
    private val sample =
        SampleRunGenerator.generate(
            scenario = SampleScenario.STAGE_WEEK_3X_FRESH,
            seed = 42,
            clock = FixedClock(boundary, seoul),
            owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b")),
        )
    private val state = requireNotNull(sample.stageState)
    private val firstGuide = sample.weeklyRunGuides.single()
    private val recognized = setOf(Id(UUID(0, 101)), Id(UUID(0, 102)))

    @Test
    fun `월요일 0시 직전에는 지난주를 유지하고 경계부터 완료 수만 초기화한다`() {
        val before = boundary.minusNanos(1)
        val previousWeek = monday.minusWeeks(1)
        val previousGuide = guide(previousWeek, before).copy(recognizedRunIds = recognized)
        val previousState = state.copy(belongingWeek = previousWeek, weeklyCompletedRuns = 2)
        val previousCursor = cursor(previousWeek, before)

        val sunday = prepare(previousState, before, guide = previousGuide, cursor = previousCursor)
        assertEquals(previousState, sunday.stageState)
        assertNull(sunday.weeklyGuide)
        assertNull(sunday.cursor)

        // weekly.guide는 현재 평가할 주의 조회 결과다. 새 주에는 아직 행이 없다.
        val result = prepare(previousState, boundary, cursor = previousCursor)

        assertEquals(previousState.copy(belongingWeek = monday, weeklyCompletedRuns = 0), result.stageState)
        assertEquals(guide(monday, boundary), result.weeklyGuide)
        assertEquals(cursor(monday, boundary), result.cursor)
        assertEquals(previousGuide.recognizedRunIds, recognized)
        assertEquals(sample.ladderReservations, result.reservations)
        assertNull(result.replacement)
    }

    @Test
    fun `처음 평가한 프로필 빈도를 고정하고 같은 주 프로필 변경으로 다시 쓰지 않는다`() {
        for (frequency in listOf(2, 5)) {
            val first = prepare(state, boundary, frequency = frequency)
            val savedGuide = requireNotNull(first.weeklyGuide)
            val savedCursor = requireNotNull(first.cursor)
            val savedState = requireNotNull(first.stageState)

            assertEquals(guide(monday, boundary, frequency = frequency), savedGuide)
            assertEquals(cursor(monday, boundary), savedCursor)
            assertEquals(state, savedState)

            val repeated =
                prepare(
                    savedState,
                    boundary.plus(Duration.ofDays(2)),
                    frequency = if (frequency == 2) 5 else 2,
                    guide = savedGuide,
                    cursor = savedCursor,
                )

            assertEquals(savedState, repeated.stageState)
            assertNull(repeated.weeklyGuide)
            assertNull(repeated.cursor)
        }
    }

    @Test
    fun `이번 주 guide가 이미 있으면 프로필 대신 저장된 빈도와 인정 기록 수를 쓴다`() {
        val now = boundary.plusSeconds(60)
        val savedGuide = guide(monday, boundary, frequency = 2).copy(recognizedRunIds = recognized)
        val previousState = state.copy(belongingWeek = monday.minusWeeks(1), weeklyCompletedRuns = 4)

        val result = prepare(previousState, now, frequency = 5, guide = savedGuide)

        assertEquals(previousState.copy(belongingWeek = monday, weeklyCompletedRuns = 2), result.stageState)
        // weeklyGuide와 cursor는 저장할 변경분이다. 기존 guide는 덮어쓰지 않는다.
        assertNull(result.weeklyGuide)
        assertEquals(cursor(monday, now), result.cursor)
        assertEquals(2, savedGuide.weeklyFrequency)
        assertEquals(listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE), savedGuide.slotKinds)
    }

    @Test
    fun `같은 주 cursor와 상태가 guide에 맞으면 평가 시각만 바뀌어도 다시 쓰지 않는다`() {
        val savedGuide = firstGuide.copy(recognizedRunIds = recognized)
        val savedState = state.copy(weeklyCompletedRuns = 2)
        val savedCursor = cursor(monday, boundary)

        val result =
            prepare(
                savedState,
                boundary.plus(Duration.ofDays(6)),
                frequency = 4,
                guide = savedGuide,
                cursor = savedCursor,
            )

        assertEquals(savedState, result.stageState)
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)
        assertEquals(sample.ladderReservations, result.reservations)
        assertNull(result.replacement)
    }

    @Test
    fun `이번 주 cursor가 있어도 guide가 없으면 평가를 건너뛰지 않는다`() {
        val now = boundary.plusSeconds(60)
        val result = prepare(state, now, frequency = 4, cursor = cursor(monday, boundary))

        assertEquals(guide(monday, now, frequency = 4), result.weeklyGuide)
        assertEquals(state, result.stageState)
    }

    @Test
    fun `이번 주 cursor가 있어도 guide와 다른 상태 캐시는 인정 기록 수로 맞춘다`() {
        val savedGuide = firstGuide.copy(recognizedRunIds = recognized)
        val savedCursor = cursor(monday, boundary)
        val staleStates =
            listOf(
                state.copy(weeklyCompletedRuns = 0),
                state.copy(belongingWeek = monday.minusWeeks(1), weeklyCompletedRuns = 4),
            )

        for (stale in staleStates) {
            val result =
                prepare(
                    stale,
                    boundary.plusSeconds(60),
                    guide = savedGuide,
                    cursor = savedCursor,
                )

            assertEquals(stale.copy(belongingWeek = monday, weeklyCompletedRuns = 2), result.stageState)
            assertNull(result.weeklyGuide)
        }
    }

    @Test
    fun `늦게 추가된 인정 기록은 빈도를 넘어도 반영하고 다음 평가에서 쓰기를 반복하지 않는다`() {
        val now = boundary.plusSeconds(60)
        val savedGuide =
            firstGuide.copy(
                recognizedRunIds = recognized + setOf(Id(UUID(0, 103)), Id(UUID(0, 104))),
                lowerStageSuggestedAt = boundary,
            )
        val savedCursor = cursor(monday, boundary)

        val result = prepare(state, now, frequency = 5, guide = savedGuide, cursor = savedCursor)

        assertEquals(state.copy(weeklyCompletedRuns = 4), result.stageState)
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)

        val repeated =
            prepare(
                result.stageState,
                now.plusSeconds(60),
                frequency = 5,
                guide = savedGuide,
                cursor = savedCursor,
            )

        assertEquals(result.stageState, repeated.stageState)
        assertNull(repeated.weeklyGuide)
        assertNull(repeated.cursor)
    }

    @Test
    fun `여러 주를 건너뛰면 현재 주 guide만 만들고 저장 후에는 다시 쓰지 않는다`() {
        val now = boundary.plus(Duration.ofDays(21))
        val week = monday.plusWeeks(3)
        val previousState = state.copy(weeklyCompletedRuns = 2)
        val result = prepare(previousState, now, frequency = 4, cursor = cursor(monday, boundary))

        assertEquals(previousState.copy(belongingWeek = week, weeklyCompletedRuns = 0), result.stageState)
        assertEquals(guide(week, now, frequency = 4), result.weeklyGuide)
        assertEquals(cursor(week, now), result.cursor)

        val repeated =
            prepare(
                result.stageState,
                now.plusSeconds(60),
                guide = result.weeklyGuide,
                cursor = result.cursor,
            )
        assertEquals(result.stageState, repeated.stageState)
        assertNull(repeated.weeklyGuide)
        assertNull(repeated.cursor)
    }

    @Test
    fun `조회한 guide가 다른 주나 사용자의 것이면 완료 수로 쓰지 않는다`() {
        val invalidGuides =
            listOf(
                firstGuide.copy(weekStart = monday.minusWeeks(1)),
                firstGuide.copy(userId = Id(UUID(0, 999))),
            )

        for (invalidGuide in invalidGuides) {
            assertThrows(IllegalArgumentException::class.java) {
                prepare(state, boundary, guide = invalidGuide)
            }
        }
    }

    @Test
    fun `주간 context overload를 port로 호출해도 주 전환을 평가한다`() {
        val port: StageRuleEngine = engine
        val result =
            port.prepare(
                state,
                sample.ladderReservations,
                FixedClock(boundary, seoul),
                WeeklyPreparationContext(weeklyFrequency = 3),
            )

        assertEquals(guide(monday, boundary), result.weeklyGuide)
        assertEquals(cursor(monday, boundary), result.cursor)
    }

    @Test
    fun `같은 시각의 시간대 변경으로 주가 달라지면 새 시간대의 주를 평가한다`() {
        // 서울 월요일 00:30은 LA 일요일 08:30이다.
        val now = boundary.plusSeconds(1800)
        val weekInLosAngeles = monday.minusWeeks(1)
        val result =
            prepare(
                state,
                now,
                cursor = cursor(monday, now),
                zone = losAngeles,
            )

        assertEquals(state.copy(belongingWeek = weekInLosAngeles, weeklyCompletedRuns = 0), result.stageState)
        assertEquals(guide(weekInLosAngeles, now, zone = losAngeles), result.weeklyGuide)
        assertEquals(cursor(weekInLosAngeles, now, losAngeles), result.cursor)
        assertEquals(monday, firstGuide.weekStart)
        assertEquals(seoul, firstGuide.zoneId)
    }

    @Test
    fun `주 날짜가 같아도 시간대가 바뀌면 cursor를 갱신하고 기존 guide는 보존한다`() {
        val now = Instant.parse("2026-10-20T12:00:00Z")
        val savedGuide = firstGuide.copy(recognizedRunIds = recognized)
        val savedState = state.copy(weeklyCompletedRuns = 2)

        val result =
            prepare(
                savedState,
                now,
                frequency = 5,
                guide = savedGuide,
                cursor = cursor(monday, boundary),
                zone = losAngeles,
            )

        assertEquals(savedState, result.stageState)
        assertNull(result.weeklyGuide)
        assertEquals(cursor(monday, now, losAngeles), result.cursor)
        assertEquals(seoul, savedGuide.zoneId)
        assertEquals(3, savedGuide.weeklyFrequency)
    }

    @Test
    fun `스테이지가 없으면 임시 상태나 guide와 cursor를 만들지 않는다`() {
        val result = prepare(null, boundary)

        assertNull(result.stageState)
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)
        assertNull(result.replacement)
        assertEquals(sample.ladderReservations, result.reservations)
    }

    @Test
    fun `기존 세 인자 port 호출도 계속 사용할 수 있다`() {
        val port: StageRuleEngine = engine
        val result = port.prepare(state, sample.ladderReservations, FixedClock(boundary, seoul))

        assertEquals(state, result.stageState)
        assertEquals(sample.ladderReservations, result.reservations)
        assertNull(result.replacement)
        assertNull(result.weeklyGuide)
        assertNull(result.cursor)
    }

    private fun prepare(
        state: StageState?,
        at: Instant,
        frequency: Int = 3,
        guide: WeeklyRunGuide? = null,
        cursor: StageRuleCursor? = null,
        zone: ZoneId = seoul,
    ): StartDecision =
        engine.prepare(
            state = state,
            reservations = sample.ladderReservations,
            clock = FixedClock(at, zone),
            weekly = WeeklyPreparationContext(weeklyFrequency = frequency, guide = guide, cursor = cursor),
        )

    private fun guide(
        week: LocalDate,
        at: Instant,
        frequency: Int = 3,
        zone: ZoneId = seoul,
    ): WeeklyRunGuide =
        firstGuide.copy(
            weekStart = week,
            zoneId = zone,
            weeklyFrequency = frequency,
            slotKinds = List(frequency - 1) { RunSlotKind.MAINTENANCE } + RunSlotKind.CHALLENGE,
            recognizedRunIds = emptySet(),
            createdAt = at,
            updatedAt = at,
        )

    private fun cursor(
        week: LocalDate,
        at: Instant,
        zone: ZoneId = seoul,
    ): StageRuleCursor =
        StageRuleCursor(
            userId = state.userId,
            lastEvaluatedAt = at,
            lastEvaluatedWeek = week,
            zoneId = zone,
        )
}
