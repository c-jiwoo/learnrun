package com.learnrun.feature.tracking.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 019 U9: 거리 0.28m에 1분 48초면 평균 페이스가 6460'49"로 보였다(2026-11-13 Z플립3). */
class AveragePaceTest {
    @Test
    fun `GPS 흔들림으로 몇십 cm만 쌓이면 평균 페이스를 비운다`() {
        assertNull(averagePaceOf(distanceMeters = 0.28, movingMs = 108_000))
        assertNull(averagePaceOf(distanceMeters = 9.99, movingMs = 5_000))
    }

    @Test
    fun `거리나 움직인 시간이 없으면 비운다`() {
        assertNull(averagePaceOf(distanceMeters = 0.0, movingMs = 60_000))
        assertNull(averagePaceOf(distanceMeters = 500.0, movingMs = 0))
    }

    @Test
    fun `최소 거리부터는 움직인 시간을 거리로 나눈 초당 km 값`() {
        assertEquals(500.0, averagePaceOf(distanceMeters = 10.0, movingMs = 5_000)!!, 1e-9)
        assertEquals(431.4, averagePaceOf(distanceMeters = 1_000.0, movingMs = 431_400)!!, 1e-9)
    }
}
