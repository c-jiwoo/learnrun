package com.learnrun.feature.stage.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HomeSwipeTest {
    @Test
    fun `천천히 놓으면 가장 가까운 단계에 멈춘다`() {
        assertEquals(5, snapTarget(position = 5.4f, velocity = 0f, start = 5, upper = 30, flingMillis = 160, flingMax = 3))
        assertEquals(6, snapTarget(position = 5.6f, velocity = 0f, start = 5, upper = 30, flingMillis = 160, flingMax = 3))
    }

    @Test
    fun `빠르게 튕기면 속도만큼 더 가되 시작 단계에서 최대 단계 수까지만 간다`() {
        // 5.2 + 10단계/초 × 0.16초 = 6.8 → 7
        assertEquals(7, snapTarget(position = 5.2f, velocity = 10f, start = 5, upper = 30, flingMillis = 160, flingMax = 3))
        assertEquals(8, snapTarget(position = 5.5f, velocity = 60f, start = 5, upper = 30, flingMillis = 160, flingMax = 3))
        assertEquals(2, snapTarget(position = 4.5f, velocity = -60f, start = 5, upper = 30, flingMillis = 160, flingMax = 3))
    }

    @Test
    fun `1단계 앞과 마지막 단계 뒤로는 가지 않는다`() {
        assertEquals(1, snapTarget(position = 0.8f, velocity = -20f, start = 1, upper = 30, flingMillis = 160, flingMax = 3))
        assertEquals(30, snapTarget(position = 30.2f, velocity = 20f, start = 30, upper = 30, flingMillis = 160, flingMax = 3))
        // 최고 단계에 닿아 지금 단계까지만 볼 수 있으면 그 단계가 끝이다.
        assertEquals(12, snapTarget(position = 11.7f, velocity = 20f, start = 11, upper = 12, flingMillis = 160, flingMax = 3))
    }

    @Test
    fun `범위를 넘친 만큼은 저항 비율로만 따라온다`() {
        assertEquals(7.5f, rubberStage(raw = 7.5f, upper = 30, resistance = 0.3f))
        assertEquals(0.7f, rubberStage(raw = 0f, upper = 30, resistance = 0.3f), 1e-6f)
        assertEquals(30.3f, rubberStage(raw = 31f, upper = 30, resistance = 0.3f), 1e-6f)
    }
}
