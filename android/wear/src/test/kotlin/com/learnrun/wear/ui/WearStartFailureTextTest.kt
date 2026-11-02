package com.learnrun.wear.ui

import com.learnrun.wear.connection.WearStartFailure
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 시작 실패 원인에 따라 기존 화면에 서로 다른 안내 문구를 표시한다. */
class WearStartFailureTextTest {
    @Test
    fun `시작 실패 원인마다 서로 다른 안내를 제공한다`() {
        val messages = WearStartFailure.entries.map(::startFailureMessage)
        assertEquals(WearStartFailure.entries.size, messages.toSet().size)
    }
}
