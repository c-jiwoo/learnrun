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

    // S15P31E104-614: "1단계보다 쉬워서 28분으로 맞췄어요", "2km로 맞췄어요"처럼 맞춘 값 뒤 조사를 받침에 맞춘다.
    @Test
    fun `ㄹ이 아닌 받침이 있으면 으로 없거나 ㄹ 받침이면 로다`() {
        assertEquals("으로", directionParticle("28분"))
        assertEquals("로", directionParticle("28분 30초"))
        assertEquals("로", directionParticle("2km"))
        assertEquals("로", directionParticle("800m"))
        assertEquals("로", directionParticle("서울"))
        assertEquals("으로", directionParticle("10"))
        assertEquals("으로", directionParticle("3"))
        assertEquals("로", directionParticle("7"))
        assertEquals("로", directionParticle("5"))
    }
}
