package com.learnrun.support

import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.stage.FoundationSamples
import com.learnrun.stage.FoundationState
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 계약 검증기 자체가 openapi.yaml 1.1.0을 제대로 읽고 위반을 잡는지 본다. */
class OpenApiContractValidatorTest {
    private val validator = OpenApiContractValidator.shared
    private val mapper = TestObjectMapper.instance

    @Test
    fun `계약 1_1_0을 읽고 콜론이 든 경로를 찾는다`() {
        assertEquals("1.1.0", validator.version)
        assertEquals("syncFoundation", validator.operationId("POST", "/api/v1/me/foundation:sync"))
        assertEquals("getFoundation", validator.operationId("GET", "/api/v1/me/foundation"))
        assertEquals("withdrawConsent", validator.operationId("POST", "/api/v1/me/consents/${UUID.randomUUID()}/withdraw"))
        assertEquals(null, validator.operationId("GET", "/api/v1/samples"))
    }

    @Test
    fun `nullable challengeGoal과 estimatedTargetTimeMs가 든 기반 상태는 통과한다`() {
        val runId = UUID.randomUUID()
        val m = FoundationSamples.measurement(runId)
        val ladderId = UUID.randomUUID()
        val state =
            FoundationState(
                revision = 1,
                updatedAt = Instant.parse("2026-10-19T00:00:00Z"),
                stage = FoundationSamples.firstStage(ladderId, m.id, challengeGoal = null),
                goalChanges = listOf(FoundationSamples.weeklyFrequencyChange()),
                measurements = listOf(m, m.copy(id = UUID.randomUUID(), estimatedTargetTimeMs = null)),
                ladderReservations = listOf(FoundationSamples.applied(FoundationSamples.awaiting(m.id), ladderId)),
                ladderHistory = emptyList(),
            )

        val violations = validator.validateResponse("GET", "/api/v1/me/foundation", 200, mapper.writeValueAsString(state))

        assertEquals(emptyList(), violations)
    }

    @Test
    fun `additionalProperties false인 요청의 모르는 필드를 잡는다`() {
        val body = mapper.valueToTree<ObjectNode>(FoundationSamples.mutation(0)).put("score", 1)

        val violations = validator.validateRequest("POST", "/api/v1/me/foundation:sync", body.toString())

        assertTrue(violations.any { "score" in it }, violations.toString())
    }

    @Test
    fun `Goal의 null 하위 값과 틀린 uuid·날짜 형식을 잡는다`() {
        val goalWithNull = """{"axis":"DURATION","durationMs":null}"""
        assertTrue(validator.validateSchema("Goal", goalWithNull).isNotEmpty())

        val error = """{"error":{"code":"X","message":"m","traceId":"t","details":{}}}"""
        assertEquals(emptyList(), validator.validateSchema("Error", error))
        assertTrue(validator.validateSchema("Error", """{"error":{"code":"X"}}""").isNotEmpty())

        val badId = """{"accessToken":"a","refreshToken":"r","tokenType":"Bearer","expiresIn":900,"userId":"not-uuid"}"""
        assertTrue(validator.validateSchema("TokenPair", badId).isNotEmpty())
    }

    @Test
    fun `정의되지 않은 상태 코드는 default 오류 응답으로 검사한다`() {
        val error = """{"error":{"code":"UNAUTHENTICATED","message":"m","traceId":"t","details":{}}}"""

        assertEquals(emptyList(), validator.validateResponse("GET", "/api/v1/me/foundation", 401, error))
        assertTrue(validator.validateResponse("GET", "/api/v1/me/foundation", 401, """{"message":"x"}""").isNotEmpty())
    }

    @Test
    fun `본문이 없어야 하는 응답과 문서에 없는 경로를 잡는다`() {
        assertEquals(emptyList(), validator.validateResponse("POST", "/api/v1/auth/logout", 204, ""))
        assertTrue(validator.validateResponse("POST", "/api/v1/auth/logout", 204, "{}").isNotEmpty())
        assertTrue(validator.validateRequest("GET", "/api/v1/samples", null).isNotEmpty())
    }

    @Test
    fun `consent-documents 응답 배열을 검사한다`() {
        fun doc(kind: String) =
            """[{"kind":"$kind","textVersion":"1.0.0","effectiveAt":"2026-10-19T00:00:00Z","requiredForSignup":true,"text":"t"}]"""
        val ok = doc("AI_FEEDBACK")
        val bad = doc("MARKETING")

        assertEquals(emptyList(), validator.validateResponse("GET", "/api/v1/consent-documents", 200, ok))
        assertTrue(validator.validateResponse("GET", "/api/v1/consent-documents", 200, bad).isNotEmpty())
    }
}
