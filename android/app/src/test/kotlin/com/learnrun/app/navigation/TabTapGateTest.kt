package com.learnrun.app.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// S15P31E104-644: 앞 탭 전환이 끝나기 전 하단 탭 입력은 버리고, 전환이 끝나지 않아도 1초 뒤에는 다시 받는다.
class TabTapGateTest {
    private var time = 0L
    private val gate = TabTapGate { time }

    @Test fun `전환이 끝나 있으면 바로 받는다`() {
        assertTrue(gate.accept(settled = true))
        gate.onNavigated()
        assertTrue(gate.accept(settled = true))
    }

    @Test fun `탭으로 옮긴 직후 전환 중이면 버린다`() {
        assertTrue(gate.accept(settled = true))
        gate.onNavigated()
        assertFalse(gate.accept(settled = false))
        time += MAX_BLOCK_MILLIS - 1
        assertFalse(gate.accept(settled = false))
    }

    @Test fun `전환이 끝나지 않아도 기다린 지 1초가 지나면 받는다`() {
        gate.onNavigated()
        time += MAX_BLOCK_MILLIS
        assertTrue(gate.accept(settled = false))
    }

    @Test fun `탭이 아닌 이동으로 전환 중이면 처음 누른 때부터 1초를 센다`() {
        time = 5_000L
        assertFalse(gate.accept(settled = false))
        time += MAX_BLOCK_MILLIS
        assertTrue(gate.accept(settled = false))
    }
}
