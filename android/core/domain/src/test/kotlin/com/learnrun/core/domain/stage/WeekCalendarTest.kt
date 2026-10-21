package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeightSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 004 T008, FR-027: 현재 주는 사용자 시간대로 계산하고 기록의 소속 주는 출발 때 고정한다. */
class WeekCalendarTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val losAngeles = ZoneId.of("America/Los_Angeles")

    @ParameterizedTest
    @CsvSource(
        "Asia/Seoul, 2026-10-25T15:00:00Z",
        "America/Los_Angeles, 2026-10-26T07:00:00Z",
        "UTC, 2026-10-26T00:00:00Z",
    )
    fun `사용자 시간대의 월요일 0시부터 새 주에 속한다`(
        zoneName: String,
        mondayInstant: String,
    ) {
        val zone = ZoneId.of(zoneName)
        val boundary = Instant.parse(mondayInstant)
        val previousWeek = LocalDate.of(2026, 10, 19)
        val nextWeek = LocalDate.of(2026, 10, 26)

        assertEquals(previousWeek, WeekCalendar.weekOf(boundary.minusNanos(1), zone))
        assertEquals(nextWeek, WeekCalendar.weekOf(boundary, zone))
        assertEquals(nextWeek, WeekCalendar.weekOf(boundary.plusNanos(1), zone))
        assertEquals(previousWeek, WeekCalendar.belongingWeek(boundary.minusNanos(1), zone))
        assertEquals(nextWeek, WeekCalendar.belongingWeek(boundary, zone))
    }

    @Test
    fun `월요일부터 일요일까지 같은 월요일 날짜를 반환한다`() {
        val monday = LocalDate.of(2026, 10, 19)

        (0L..6L).forEach { dayOffset ->
            val instant =
                monday
                    .plusDays(dayOffset)
                    .atTime(12, 0)
                    .atZone(seoul)
                    .toInstant()

            assertEquals(monday, WeekCalendar.weekOf(instant, seoul), "dayOffset=$dayOffset")
            assertEquals(monday, WeekCalendar.belongingWeek(instant, seoul), "dayOffset=$dayOffset")
        }
    }

    @Test
    fun `일요일 23시 50분에 출발하고 월요일에 끝난 기록은 출발 주에 남는다`() {
        val startedAt = Instant.parse("2026-10-25T14:50:00Z")
        val endedAt = Instant.parse("2026-10-25T15:20:00Z")
        val snapshot = startSnapshot(startedAt, seoul)

        assertEquals(LocalDate.of(2026, 10, 26), WeekCalendar.weekOf(endedAt, seoul))
        assertEquals(LocalDate.of(2026, 10, 19), WeekCalendar.belongingWeek(startedAt, seoul))
        assertEquals(LocalDate.of(2026, 10, 19), snapshot.belongingWeek)
        assertEquals(snapshot, snapshot.validateAgainst(startedAt).getOrNull())
    }

    @Test
    fun `같은 시각이라도 현재 주는 전달받은 사용자 시간대로 계산한다`() {
        // 서울 월요일 00:30, LA 일요일 08:30이다.
        val instant = Instant.parse("2026-10-18T15:30:00Z")

        assertEquals(LocalDate.of(2026, 10, 19), WeekCalendar.weekOf(instant, seoul))
        assertEquals(LocalDate.of(2026, 10, 12), WeekCalendar.weekOf(instant, losAngeles))
        assertEquals(LocalDate.of(2026, 10, 19), WeekCalendar.belongingWeek(instant, seoul))
        assertEquals(LocalDate.of(2026, 10, 12), WeekCalendar.belongingWeek(instant, losAngeles))
        assertEquals(LocalDate.of(2026, 10, 19), WeekCalendar.weekOf(instant, seoul))
    }

    @Test
    fun `시간대를 바꿔 현재 주를 계산해도 저장된 시작 조건의 소속 주는 유지한다`() {
        val startedAt = Instant.parse("2026-10-18T15:30:00Z")
        val snapshot = startSnapshot(startedAt, seoul)
        val weekInNewZone = WeekCalendar.weekOf(startedAt, losAngeles)

        assertEquals(LocalDate.of(2026, 10, 12), weekInNewZone)
        assertNotEquals(snapshot.belongingWeek, weekInNewZone)
        assertEquals(LocalDate.of(2026, 10, 19), snapshot.belongingWeek)
        assertEquals(LocalDate.of(2026, 10, 19), snapshot.localDate)
        assertEquals(seoul, snapshot.zoneId)
        assertEquals(snapshot.belongingWeek, WeekCalendar.belongingWeek(startedAt, snapshot.zoneId))
        assertEquals(snapshot, snapshot.validateAgainst(startedAt).getOrNull())
    }

    private fun startSnapshot(
        startedAt: Instant,
        zoneId: ZoneId,
    ): RunStartSnapshot =
        RunStartSnapshot(
            runId = requireNotNull(Id.parse("0b5f8e1a-2c3d-4e4f-9a0b-1c2d3e4f5a6b").getOrNull()),
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = null,
            currentStageNumber = null,
            selectedStageNumber = null,
            challengeStageNumber = null,
            challengeGoal = null,
            targetPace = null,
            zoneId = zoneId,
            localDate = startedAt.atZone(zoneId).toLocalDate(),
            belongingWeek = WeekCalendar.belongingWeek(startedAt, zoneId),
            weightKg = RunStartSnapshot.DEFAULT_WEIGHT_KG,
            weightSource = WeightSource.DEFAULT,
            aiConsentId = null,
            trainingConsentId = null,
            autoPause = true,
        )
}
