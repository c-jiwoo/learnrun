package com.learnrun.core.designsystem.component.diorama

import org.junit.Assert.assertEquals
import org.junit.Test

// 목표 설정 머리 소품의 숫자 글자와 채움 비율(T198).
class SettingsObjectTextTest {
    @Test
    fun `깃발 숫자는 소수점 첫째 자리까지 반올림하고 0은 뗀다`() {
        assertEquals("21.1", finishFlagText("21.0975"))
        assertEquals("42.2", finishFlagText("42.195"))
        assertEquals("5", finishFlagText("5"))
        assertEquals("10", finishFlagText("10.0"))
        assertEquals("3.5", finishFlagText(" 3.5 "))
    }

    @Test
    fun `값이 비면 대시를 그리고 숫자가 아니면 그대로 둔다`() {
        assertEquals(SETTINGS_OBJECT_EMPTY, finishFlagText(""))
        assertEquals(SETTINGS_OBJECT_EMPTY, finishFlagText("  "))
        assertEquals(SETTINGS_OBJECT_EMPTY, stopwatchText(""))
        assertEquals("40", stopwatchText("40"))
        assertEquals("12", finishFlagText("12."))
        assertEquals("abc", finishFlagText("abc"))
    }

    @Test
    fun `채움 비율은 기준값으로 나누고 0에서 1 사이로 자른다`() {
        assertEquals(0.5f, fillRatio("120", 240f), 0.0001f)
        assertEquals(1f, fillRatio("240", 240f), 0.0001f)
        assertEquals(1f, fillRatio("300", 240f), 0.0001f)
        assertEquals(1f, fillRatio("42.195", 42.195f), 0.0001f)
        assertEquals(0f, fillRatio("", 240f), 0.0001f)
        assertEquals(0f, fillRatio("-5", 240f), 0.0001f)
        assertEquals(0f, fillRatio("abc", 42.195f), 0.0001f)
    }
}
