package com.learnrun.core.designsystem.component.diorama

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RunnerCrowdTest {
    @Test
    fun `홀수 번째 재생은 그대로, 짝수 번째 재생은 좌우를 뒤집는다`() {
        assertEquals(listOf(false, true, false, true), (1..4).map(::crowdFlipped))
    }
}
