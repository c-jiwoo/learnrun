package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.PaceRange
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// S15P31E104-574: 페이스 판정과 "N초 늦춰요·당겨요"는 화면에 보이는 초 단위 값과 맞아야 하고, 방향이 틀린 차이는 보이지 않는다.
class PaceSideTest {
    // 7'31"~8'01"
    private val target = PaceRange(451.0, 481.0)

    @Test
    fun `화면에 경계와 같은 값으로 보이면 범위 안이다`() {
        // 481.4초/km는 화면에 8'01"로 보인다.
        assertEquals(PaceState.IN_RANGE, paceSide(481.4, target))
        assertEquals(PaceState.IN_RANGE, paceSide(450.6, target))
        assertEquals(PaceState.SLOW, paceSide(481.6, target))
        assertEquals(PaceState.FAST, paceSide(450.4, target))
    }

    @Test
    fun `확정 상태와 같은 쪽 경계 밖일 때만 차이를 준다`() {
        assertEquals(20L, paceGapSeconds(431.0, target, PaceState.FAST))
        assertEquals(2L, paceGapSeconds(483.0, target, PaceState.SLOW))
    }

    @Test
    fun `확정 상태는 빠름인데 지금 페이스가 범위 안이거나 느리면 차이가 없다`() {
        // QA 3차 F42: 7'43"(463초)와 8'03"(483초)에 '1초 늦춰요'가 나왔다.
        assertNull(paceGapSeconds(463.0, target, PaceState.FAST))
        assertNull(paceGapSeconds(483.0, target, PaceState.FAST))
        assertNull(paceGapSeconds(463.0, target, PaceState.SLOW))
        assertNull(paceGapSeconds(400.0, target, PaceState.IN_RANGE))
        assertNull(paceGapSeconds(400.0, target, null))
    }

    @Test
    fun `값이 아닌 페이스는 빠름으로 판정하지 않고 차이도 없다`() {
        assertEquals(PaceState.IN_RANGE, paceSide(Double.NaN, target))
        assertNull(paceGapSeconds(Double.NaN, target, PaceState.FAST))
    }
}
