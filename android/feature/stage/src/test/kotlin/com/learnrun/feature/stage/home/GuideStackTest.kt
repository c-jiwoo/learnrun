package com.learnrun.feature.stage.home

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** S15P31E104-663: 섬 띠는 아래 안내가 다 접히거나 펼쳐진 뒤의 높이로 정한다. */
class GuideStackTest {
    @Test
    fun `빈 칸은 간격 없이 건너뛴다`() {
        assertEquals(0, guideStackHeight(listOf(0, 0, 0), gap = 12))
        assertEquals(300, guideStackHeight(listOf(0, 300, 0), gap = 12))
        assertEquals(300 + 12 + 80, guideStackHeight(listOf(0, 300, 80), gap = 12))
        assertEquals(40 + 12 + 300 + 12 + 80, guideStackHeight(listOf(40, 300, 80), gap = 12))
    }

    @Test
    fun `안내를 접으면 카드 칸만 빠진 높이가 된다`() {
        assertEquals(40 + 12 + 80, guideStackHeight(listOf(40, 0, 80), gap = 12))
    }
}
