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

    // S15P31E104-614: 값 뒤 방향 조사를 받침에 맞춘다("28분으로", "2km로"). 2026-11-16부터 첫 여정 안내는 값을 쓰지 않는다.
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

    // 홈 지형·정상 안내: "4.38km가"처럼 영문 단위 끝 m을 받침으로 보지 않는다(S15P31E104-633).
    @Test
    fun `주격 조사와 서술 어미도 같은 받침 규칙을 쓴다`() {
        assertEquals("가", subjectParticle("4.38km"))
        assertEquals("이", subjectParticle("10분"))
        assertEquals("가", subjectParticle("쉬지 않고 2분 57초"))
        assertEquals("이에요", copulaEnding("숲"))
        assertEquals("예요", copulaEnding("바다"))
        assertEquals("이에요", copulaEnding("강변"))
    }
}
