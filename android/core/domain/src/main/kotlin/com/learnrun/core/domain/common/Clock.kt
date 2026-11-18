package com.learnrun.core.domain.common

import com.learnrun.core.domain.model.Id
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

/** 모든 시각은 이 port로 얻는다. 테스트에서 고정한다. */
interface Clock {
    fun now(): Instant

    /** 사용자 기기의 현재 시간대. 저장된 달력 소속을 다시 계산하는 데 쓰지 않는다. */
    fun zoneId(): ZoneId
}

/** 모든 id는 이 port로 만든다. 테스트에서 고정한다. */
interface IdGenerator {
    fun newId(): Id
}

object SystemClock : Clock {
    // 계약 시각은 밀리초다. Android 14+ Instant.now()는 마이크로초까지 나와 Room(epoch millis)에 저장한 값과 달라진다.
    override fun now(): Instant = Instant.now().truncatedTo(ChronoUnit.MILLIS)

    override fun zoneId(): ZoneId = ZoneId.systemDefault()
}

object RandomIdGenerator : IdGenerator {
    override fun newId(): Id = Id(UUID.randomUUID())
}
