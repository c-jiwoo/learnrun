package com.learnrun.stage

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.auth.AccessTokenClaims
import com.learnrun.auth.AccountSessionReader
import com.learnrun.auth.JwtService
import com.learnrun.auth.SecurityConfig
import com.learnrun.auth.SessionStatus
import com.learnrun.consent.ConsentDocument
import com.learnrun.consent.ConsentDocumentController
import com.learnrun.consent.ConsentDocumentService
import com.learnrun.consent.ConsentKind
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.time.ClockConfig
import com.learnrun.support.OpenApiContractValidator
import com.learnrun.support.TestTokens
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.BDDMockito.given
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * DB 없이 웹 계층을 확인한다: JWT 필터·SecurityConfig, 공통 오류 응답 형식, 모르는 필드 400, 공개 경로.
 * 응답은 모두 openapi.yaml과 대조한다.
 */
@WebMvcTest(controllers = [FoundationController::class, ConsentDocumentController::class])
@Import(SecurityConfig::class, JwtService::class, ClockConfig::class)
@ActiveProfiles("test")
class FoundationWebTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @MockitoBean
    private lateinit var service: FoundationSyncService

    @MockitoBean
    private lateinit var sessions: AccountSessionReader

    @MockitoBean
    private lateinit var consentDocuments: ConsentDocumentService

    private val contract = OpenApiContractValidator.shared
    private val userId = UUID.randomUUID()
    private val sessionId = UUID.randomUUID()
    private val token = TestTokens.access(userId, sessionId)
    private val emptyState =
        FoundationState(0, Instant.parse("2026-10-19T00:00:00Z"), null, emptyList(), emptyList(), emptyList(), emptyList())

    @BeforeEach
    fun activeSession() {
        given(sessions.status(AccessTokenClaims(userId, sessionId))).willReturn(SessionStatus.ACTIVE)
    }

    @Test
    fun `유효한 access token이면 JWT subject 계정으로 기반 상태를 읽는다`() {
        given(service.get(userId)).willReturn(emptyState)

        val result = perform(get(FOUNDATION).bearer(token))

        assertEquals(200, result.response.status)
        contract.assertValid(result)
    }

    @Test
    fun `token이 없거나 깨졌거나 session이 폐기됐으면 401이다`() {
        given(sessions.status(AccessTokenClaims(userId, sessionId))).willReturn(SessionStatus.REVOKED)

        listOf(get(FOUNDATION), get(FOUNDATION).bearer("broken"), get(FOUNDATION).bearer(token)).forEach { request ->
            val result = perform(request)
            assertEquals(401, result.response.status)
            assertEquals(ErrorCodes.UNAUTHENTICATED, error(result)["code"].asText())
            contract.assertValidResponse(result)
        }
        verifyNoInteractions(service)
    }

    @Test
    fun `삭제 대기 계정은 403 ACCOUNT_BLOCKED이다`() {
        given(sessions.status(AccessTokenClaims(userId, sessionId))).willReturn(SessionStatus.ACCOUNT_BLOCKED)

        val result = perform(get(FOUNDATION).bearer(token))

        assertEquals(403, result.response.status)
        assertEquals(ErrorCodes.ACCOUNT_BLOCKED, error(result)["code"].asText())
        contract.assertValidResponse(result)
    }

    @Test
    fun `동의 문구 조회는 token 없이 열려 있고 깨진 token도 막지 않는다`() {
        val doc = ConsentDocument(ConsentKind.AI_FEEDBACK, "1.0.0", Instant.parse("2026-10-19T00:00:00Z"), true, "본문")
        given(consentDocuments.current()).willReturn(listOf(doc))

        listOf(get(CONSENT_DOCUMENTS), get(CONSENT_DOCUMENTS).bearer("broken")).forEach { request ->
            val result = perform(request)
            assertEquals(200, result.response.status)
            contract.assertValid(result)
        }
    }

    @Test
    fun `모르는 필드·타입이 다른 값·필수 값 누락은 400 VALIDATION_FAILED이다`() {
        val valid = objectMapper.valueToTree<ObjectNode>(FoundationSamples.mutation(0))
        val bodies =
            listOf(
                valid.deepCopy().put("score", 1) to "score",
                valid.deepCopy().put("baseRevision", "1") to "baseRevision",
                valid.deepCopy().put("baseRevision", 1.5) to "baseRevision",
                valid.deepCopy().apply { remove("goalChanges") } to "goalChanges",
            )

        bodies.forEach { (body, path) ->
            val result = perform(post(SYNC).bearer(token).json(body.toString()))
            assertEquals(400, result.response.status, body.toString())
            assertEquals(ErrorCodes.VALIDATION_FAILED, error(result)["code"].asText())
            assertEquals(path, error(result)["details"]["path"].asText())
            contract.assertValidResponse(result)
        }
        verifyNoInteractions(service)
    }

    @Test
    fun `서비스의 충돌·업무 규칙 예외는 계약의 오류 형식으로 나간다`() {
        given(service.sync(eqValue(userId), anyValue())).willThrow(
            ConflictException(
                ErrorCodes.REVISION_CONFLICT,
                "충돌",
                mapOf("currentRevision" to 2),
            ),
        )

        val result = perform(post(SYNC).bearer(token).json(objectMapper.writeValueAsString(FoundationSamples.mutation(0))))

        assertEquals(409, result.response.status)
        val body = error(result)
        assertEquals(ErrorCodes.REVISION_CONFLICT, body["code"].asText())
        assertEquals(2, body["details"]["currentRevision"].asInt())
        assertTrue(body["traceId"].asText().isNotBlank())
        contract.assertValid(result)
    }

    @Test
    fun `없는 경로도 같은 오류 형식이다`() {
        val result = perform(get("/api/v1/me/unknown").bearer(token))

        assertEquals(404, result.response.status)
        assertEquals(ErrorCodes.NOT_FOUND, error(result)["code"].asText())
    }

    // Kotlin non-null 인자 자리에 Mockito matcher를 쓰기 위한 helper
    private fun <T> anyValue(): T {
        ArgumentMatchers.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }

    private fun <T> eqValue(value: T): T {
        ArgumentMatchers.eq(value)
        return value
    }

    private fun perform(request: MockHttpServletRequestBuilder): MvcResult = mockMvc.perform(request).andReturn()

    private fun error(result: MvcResult) = objectMapper.readTree(result.response.contentAsString)["error"]

    private fun MockHttpServletRequestBuilder.bearer(value: String) = header("Authorization", "Bearer $value")

    private fun MockHttpServletRequestBuilder.json(body: String) = contentType(MediaType.APPLICATION_JSON).content(body)

    companion object {
        private const val FOUNDATION = "/api/v1/me/foundation"
        private const val SYNC = "/api/v1/me/foundation:sync"
        private const val CONSENT_DOCUMENTS = "/api/v1/consent-documents"
    }
}
