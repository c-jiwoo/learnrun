package com.learnrun

import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.SpringBootApplication
import kotlin.test.assertNotNull

class LearnRunServerApplicationTest {
    @Test
    fun `메인 클래스에 SpringBootApplication이 붙어 있다`() {
        assertNotNull(LearnRunServerApplication::class.java.getAnnotation(SpringBootApplication::class.java))
    }
}
