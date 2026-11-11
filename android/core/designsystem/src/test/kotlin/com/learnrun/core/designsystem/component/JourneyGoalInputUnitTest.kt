package com.learnrun.core.designsystem.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class JourneyGoalInputUnitTest {
    @Test
    fun `분은 숫자만 3자리까지 남기고 초는 받지 않는다`() {
        assertEquals("28", JourneyGoalInputUnit.MINUTES.filter("28"))
        assertEquals("281", JourneyGoalInputUnit.MINUTES.filter("28:13"))
        assertEquals("30", JourneyGoalInputUnit.MINUTES.filter("30분"))
        assertEquals("", JourneyGoalInputUnit.MINUTES.filter("-."))
    }

    @Test
    fun `km는 소수점 하나와 소수 첫째 자리까지 남긴다`() {
        assertEquals("4.6", JourneyGoalInputUnit.KILOMETERS.filter("4.6"))
        assertEquals("4.6", JourneyGoalInputUnit.KILOMETERS.filter("4.65"))
        assertEquals("4.", JourneyGoalInputUnit.KILOMETERS.filter("4."))
        assertEquals("4.6", JourneyGoalInputUnit.KILOMETERS.filter("4.6.1"))
        assertEquals("4.6", JourneyGoalInputUnit.KILOMETERS.filter("4,6"))
        assertEquals("10", JourneyGoalInputUnit.KILOMETERS.filter("10km"))
        assertEquals("421", JourneyGoalInputUnit.KILOMETERS.filter("4219"))
        assertEquals(".5", JourneyGoalInputUnit.KILOMETERS.filter(".5"))
    }
}
