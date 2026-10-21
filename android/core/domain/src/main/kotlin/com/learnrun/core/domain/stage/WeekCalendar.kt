package com.learnrun.core.domain.stage

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

object WeekCalendar {
    fun weekOf(
        instant: Instant,
        zoneId: ZoneId,
    ): LocalDate =
        instant
            .atZone(zoneId)
            .toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** 출발 시각과 당시 시간대로 계산해 저장하며, 저장된 소속 주는 다시 계산하지 않는다. */
    fun belongingWeek(
        startedAt: Instant,
        zoneId: ZoneId,
    ): LocalDate = weekOf(startedAt, zoneId)
}
