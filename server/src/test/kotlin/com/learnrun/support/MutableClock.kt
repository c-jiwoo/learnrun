package com.learnrun.support

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** 테스트가 서버 시각을 정하고 옮기는 Clock. `@Primary` bean으로 등록해 기본 Clock 대신 쓴다. */
class MutableClock(
    @Volatile var now: Instant = Instant.now().truncatedTo(ChronoUnit.MILLIS),
) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = now

    fun advance(duration: Duration): Instant {
        now = now.plus(duration)
        return now
    }
}
