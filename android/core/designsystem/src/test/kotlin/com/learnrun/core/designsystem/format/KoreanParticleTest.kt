package com.learnrun.core.designsystem.format

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// T189: "넣은 목표 40분은", "넣은 목표 8km는"처럼 넣은 값 뒤 조사를 받침에 맞춘다.
class KoreanParticleTest {
    @Test
    fun `받침이 있으면 은 없으면 는이다`() {
        assertEquals("은", topicParticle("40분"))
        assertEquals("는", topicParticle("28분 30초"))
        assertEquals("는", topicParticle("8km"))
        assertEquals("는", topicParticle("800m"))
        assertEquals("은", topicParticle("10"))
        assertEquals("는", topicParticle("5"))
    }
}
