package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.uuidV4
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/** 테스트용 고정 시계. [advance]로만 움직인다. */
class FixedClock(
    private var instant: Instant,
    private var zone: ZoneId,
) : Clock {
    override fun now(): Instant = instant

    override fun zoneId(): ZoneId = zone

    fun advance(duration: Duration) {
        instant = instant.plus(duration)
    }

    fun moveTo(zoneId: ZoneId) {
        zone = zoneId
    }
}

/** seed가 같으면 같은 순서로 같은 UUIDv4를 내는 id 생성기. */
class SeededIdGenerator(
    seed: Long,
) : IdGenerator {
    private val random = Random(seed)

    override fun newId(): Id = uuidV4(random)
}
