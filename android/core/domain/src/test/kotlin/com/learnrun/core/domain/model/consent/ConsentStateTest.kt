package com.learnrun.core.domain.model.consent

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class ConsentStateTest {
    private val user = Id(UUID.fromString("00000000-0000-4000-8000-000000000001"))
    private val at = Instant.parse("2026-10-20T00:00:00Z")
    private val versions = mapOf(ConsentKind.AI_FEEDBACK to "v2")

    private fun record(
        id: String,
        agreedAt: Instant = at,
        textVersion: String = "v2",
        withdrawnAt: Instant? = null,
    ) = ConsentRecord(Id(UUID.fromString(id)), user, ConsentKind.AI_FEEDBACK, textVersion, agreedAt, withdrawnAt, withdrawnAt, agreedAt)

    @Test
    fun `시각이 같으면 서버처럼 id 문자열이 큰 행을 최신으로 본다`() {
        val bigger = record("ffffffff-0000-4000-8000-000000000000", withdrawnAt = at)
        val smaller = record("0fffffff-0000-4000-8000-000000000000")

        listOf(listOf(bigger, smaller), listOf(smaller, bigger)).forEach { records ->
            val ai = ConsentState.from(records, versions).of(ConsentKind.AI_FEEDBACK)
            assertEquals(bigger.id, ai.consentId)
            assertEquals(ConsentStatus.WITHDRAWN, ai.status)
        }
    }

    @Test
    fun `서버가 옛 문구라 지운 동의는 RECONSENT_REQUIRED로 남고 동의 id는 없다`() {
        val state = ConsentState.from(emptyList(), versions, reconsentSince = mapOf(ConsentKind.AI_FEEDBACK to at))

        val ai = state.of(ConsentKind.AI_FEEDBACK)
        assertEquals(ConsentStatus.RECONSENT_REQUIRED, ai.status)
        assertNull(ai.consentId)
        assertNull(state.snapshot().aiConsentId)
        assertEquals(ConsentStatus.NOT_GRANTED, state.of(ConsentKind.TRAINING).status)
    }

    @Test
    fun `지운 동의보다 앞서 철회한 행이 최신이어도 재동의를 묻는다`() {
        val earlier = record("00000000-0000-4000-8000-0000000000aa", agreedAt = at.minusSeconds(600), withdrawnAt = at.minusSeconds(300))

        val ai = ConsentState.from(listOf(earlier), versions, mapOf(ConsentKind.AI_FEEDBACK to at)).of(ConsentKind.AI_FEEDBACK)

        assertEquals(ConsentStatus.RECONSENT_REQUIRED, ai.status)
        assertNull(ai.consentId)
    }

    @Test
    fun `지운 뒤 다시 동의한 행이 있으면 그 행으로 판단한다`() {
        val renewed = record("00000000-0000-4000-8000-0000000000bb", agreedAt = at.plusSeconds(60))

        val ai = ConsentState.from(listOf(renewed), versions, mapOf(ConsentKind.AI_FEEDBACK to at)).of(ConsentKind.AI_FEEDBACK)

        assertEquals(ConsentStatus.GRANTED, ai.status)
        assertEquals(renewed.id, ai.consentId)
    }
}
