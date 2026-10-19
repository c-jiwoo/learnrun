package com.learnrun.shared

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.LoggingEvent
import com.learnrun.shared.logging.LogRedactor
import com.learnrun.shared.logging.RedactingMessageConverter
import com.learnrun.support.TestTokens
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LogRedactorTest {
    private val jwt = TestTokens.access(UUID.randomUUID(), UUID.randomUUID())

    @Test
    fun `token은 JWT 모양·Bearer·키 이름 어느 쪽이든 지운다`() {
        val text =
            """Authorization: Bearer $jwt {"refreshToken":"opaque-refresh-value","idToken":"google-id"} accessToken=abc.def nonce=xyz"""

        val redacted = LogRedactor.redact(text)

        listOf(jwt, "opaque-refresh-value", "google-id", "abc.def", "xyz").forEach { assertFalse(it in redacted, "$it 이 남았다: $redacted") }
        assertTrue("Bearer [REDACTED]" in redacted)
    }

    @Test
    fun `생년월일과 좌표를 지운다`() {
        val text =
            """{"birthDate":"2010-03-04","latitude":37.566535,"longitude":126.977969} """ +
                "birthDate=2010-03-04 at 37.566535, 126.977969"

        val redacted = LogRedactor.redact(text)

        listOf("2010-03-04", "37.566535", "126.977969").forEach { assertFalse(it in redacted, "$it 이 남았다: $redacted") }
    }

    @Test
    fun `소수 3자리 좌표 쌍도 지우고 이미 가린 값은 다시 가리지 않는다`() {
        val redacted = LogRedactor.redact("at 37.5665, 126.978 refreshToken=$jwt")

        listOf("37.5665", "126.978", jwt).forEach { assertFalse(it in redacted, "$it 이 남았다: $redacted") }
        assertFalse("[REDACTED]]" in redacted, redacted)
    }

    @Test
    fun `민감하지 않은 값은 그대로 둔다`() {
        val text = "runId=0b7c sync revision=3 distanceMeters=5000.0 pace=390"

        assertEquals(text, LogRedactor.redact(text))
    }

    @Test
    fun `logback 메시지 변환기가 인자로 넘긴 값도 거른다`() {
        val context = LoggerContext()
        val converter = RedactingMessageConverter().apply { this.context = context }
        val event =
            LoggingEvent(
                javaClass.name,
                context.getLogger("test"),
                Level.INFO,
                "가입 요청 birthDate={} token={}",
                null,
                arrayOf("2010-03-04", jwt),
            )

        val line = converter.convert(event)

        assertFalse("2010-03-04" in line)
        assertFalse(jwt in line)
    }
}
