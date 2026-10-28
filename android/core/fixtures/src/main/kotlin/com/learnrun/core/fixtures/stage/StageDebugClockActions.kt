package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.common.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** 테스트 공간에서만 고정 시각을 쓰고, reset 뒤에는 실제 시계를 다시 읽는다. */
class StageDebugClockActions(
    private val real: Clock,
) : Clock {
    private data class Fixed(
        val instant: Instant,
        val zone: ZoneId,
    )

    @Volatile
    private var fixed: Fixed? = null

    override fun now(): Instant = fixed?.instant ?: real.now()

    override fun zoneId(): ZoneId = fixed?.zone ?: real.zoneId()

    fun baseline() {
        fixed = Fixed(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    }

    fun nextMonday() {
        val zone = zoneId()
        val monday = now().atZone(zone).toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
        fixed = Fixed(monday.atStartOfDay(zone).toInstant(), zone)
    }

    fun changeZone(zone: ZoneId) {
        fixed = Fixed(now(), zone)
    }

    fun reset() {
        fixed = null
    }
}
