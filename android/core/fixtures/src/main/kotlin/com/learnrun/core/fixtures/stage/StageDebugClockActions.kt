package com.learnrun.core.fixtures.stage

import com.learnrun.core.domain.common.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * debug 빌드의 앱 전체 시계. 고정 시각을 쓰다가 reset 뒤에는 실제 시계를 다시 읽는다.
 * 004 샘플 테스트 공간(기준 월요일·다음 월요일)과 012 알림 확인 메뉴(시각 지정, T087)가 같은 인스턴스를 옮긴다.
 */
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

    val isFixed: Boolean
        get() = fixed != null

    /** 지정한 시각에 멈춘다. 시간대는 지금 시계의 값을 그대로 쓴다. */
    fun fix(
        instant: Instant,
        zone: ZoneId = zoneId(),
    ) {
        fixed = Fixed(instant, zone)
    }

    fun changeZone(zone: ZoneId) {
        fixed = Fixed(now(), zone)
    }

    fun reset() {
        fixed = null
    }
}
