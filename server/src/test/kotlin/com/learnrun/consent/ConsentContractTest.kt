package com.learnrun.consent

import com.fasterxml.jackson.databind.JsonNode
import com.learnrun.support.EmbeddedPostgresIntegrationTest
import com.learnrun.support.TestAccount
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.MvcResult
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T117: `GET·POST /me/consents`, `POST /me/consents/{consentId}/withdraw`를 openapi.yaml 1.1.0과 대조한다(embedded PostgreSQL 16). */
class ConsentContractTest : EmbeddedPostgresIntegrationTest() {
    @Test
    fun `동의가 없는 계정은 빈 이력과 종류별 NOT_GRANTED를 받는다`() {
        val account = createAccount()

        val view = json(get(account, CONSENTS))

        assertTrue(view["records"].isEmpty)
        assertEquals(listOf("AI_FEEDBACK", "TRAINING"), view["effective"].map { it["kind"].asText() })
        assertTrue(view["effective"].all { it["status"].asText() == "NOT_GRANTED" && it["consentId"].isNull })
    }

    @Test
    fun `현재 문구에 동의하면 201 ConsentRecord를 주고 효력이 GRANTED가 된다`() {
        val account = createAccount()

        val result = record(account, ConsentKind.AI_FEEDBACK)

        assertEquals(201, result.response.status, result.response.contentAsString)
        val created = json(result)
        assertEquals("AI_FEEDBACK", created["kind"].asText())
        assertEquals(ConsentSamples.SEED_VERSION, created["textVersion"].asText())
        assertTrue(created["withdrawnAt"].isNull && created["withdrawalObservedAt"].isNull)
        assertEquals(created["agreedAt"], created["serverReceivedAt"])

        val view = json(get(account, CONSENTS))
        assertEquals(listOf(created), view["records"].toList())
        val ai = view["effective"].single { it["kind"].asText() == "AI_FEEDBACK" }
        assertEquals("GRANTED", ai["status"].asText())
        assertEquals(created["id"], ai["consentId"])
        assertEquals("NOT_GRANTED", view["effective"].single { it["kind"].asText() == "TRAINING" }["status"].asText())
    }

    @Test
    fun `1_1_0 agreedObservedAt을 보내면 그 시각을 agreedAt으로 쓰고 서버 수신 시각은 따로 둔다`() {
        val account = createAccount()
        val observed = Instant.now().minusSeconds(600).truncatedTo(ChronoUnit.MILLIS)
        val body =
            mapOf(
                "mutationId" to UUID.randomUUID().toString(),
                "kind" to "TRAINING",
                "textVersion" to ConsentSamples.SEED_VERSION,
                "agreedObservedAt" to observed.toString(),
            )

        val result = post(account, CONSENTS, body)

        assertEquals(201, result.response.status, result.response.contentAsString)
        val created = json(result)
        assertEquals(observed, Instant.parse(created["agreedAt"].asText()))
        assertTrue(Instant.parse(created["serverReceivedAt"].asText()).isAfter(observed))
    }

    @Test
    fun `현재가 아닌 문구 버전은 409 CONSENT_VERSION_CHANGED다`() {
        val account = createAccount()

        val result = record(account, ConsentKind.TRAINING, textVersion = "0.9.0")

        assertEquals(409, result.response.status)
        val error = json(result)["error"]
        assertEquals("CONSENT_VERSION_CHANGED", error["code"].asText())
        assertEquals(ConsentSamples.SEED_VERSION, error["details"]["currentTextVersion"].asText())
    }

    @Test
    fun `같은 mutationId는 원래 응답을 돌려주고 다른 body는 409 MUTATION_CONFLICT다`() {
        val account = createAccount()
        val mutationId = UUID.randomUUID()
        val first = json(record(account, ConsentKind.AI_FEEDBACK, mutationId = mutationId))

        val again = record(account, ConsentKind.AI_FEEDBACK, mutationId = mutationId)
        assertEquals(201, again.response.status)
        assertEquals(first, json(again))

        val other = record(account, ConsentKind.TRAINING, mutationId = mutationId)
        assertEquals(409, other.response.status)
        assertEquals("MUTATION_CONFLICT", json(other)["error"]["code"].asText())
    }

    @Test
    fun `철회하면 200 ConsentRecord에 철회 시각이 있고 재시도도 같은 결과다`() {
        val account = createAccount()
        val id = json(record(account, ConsentKind.TRAINING))["id"].asText()
        val observedAt = Instant.now()

        val result = withdraw(account, id, observedAt)

        assertEquals(200, result.response.status, result.response.contentAsString)
        val withdrawn = json(result)
        assertEquals(id, withdrawn["id"].asText())
        assertTrue(!withdrawn["withdrawnAt"].isNull && !withdrawn["withdrawalObservedAt"].isNull)

        val retry = withdraw(account, id, observedAt.plusSeconds(30))
        assertEquals(200, retry.response.status)
        assertEquals(withdrawn, json(retry))
        val training = json(get(account, CONSENTS))["effective"].single { it["kind"].asText() == "TRAINING" }
        assertEquals("WITHDRAWN", training["status"].asText())
        assertEquals(id, training["consentId"].asText())
    }

    @Test
    fun `없는 동의나 다른 계정의 동의를 철회하면 404다`() {
        val account = createAccount()
        val other = createAccount()
        val othersId = json(record(other, ConsentKind.AI_FEEDBACK))["id"].asText()

        listOf(UUID.randomUUID().toString(), othersId).forEach { id ->
            val result = withdraw(account, id, Instant.now())
            assertEquals(404, result.response.status)
            assertEquals("NOT_FOUND", json(result)["error"]["code"].asText())
        }
        assertTrue(json(get(other, CONSENTS))["records"].single()["withdrawnAt"].isNull)
    }

    @Test
    fun `계약에 없는 필드는 400이고 인증이 없으면 401이다`() {
        val account = createAccount()
        val body =
            mapOf(
                "mutationId" to UUID.randomUUID().toString(),
                "kind" to "AI_FEEDBACK",
                "textVersion" to ConsentSamples.SEED_VERSION,
                "agreedAt" to Instant.now().toString(),
            )

        val unknown = post(account, CONSENTS, body, checkRequest = false)
        assertEquals(400, unknown.response.status)
        assertEquals("VALIDATION_FAILED", json(unknown)["error"]["code"].asText())

        val anonymous = get(null, CONSENTS)
        assertEquals(401, anonymous.response.status)
        assertEquals("UNAUTHENTICATED", json(anonymous)["error"]["code"].asText())
    }

    private fun record(
        account: TestAccount,
        kind: ConsentKind,
        textVersion: String = ConsentSamples.SEED_VERSION,
        mutationId: UUID = UUID.randomUUID(),
    ): MvcResult = post(account, CONSENTS, mapOf("mutationId" to mutationId.toString(), "kind" to kind.name, "textVersion" to textVersion))

    private fun withdraw(
        account: TestAccount,
        consentId: String,
        observedAt: Instant,
    ): MvcResult =
        post(
            account,
            "$CONSENTS/$consentId/withdraw",
            mapOf("mutationId" to UUID.randomUUID().toString(), "observedAt" to observedAt.toString()),
        )

    private fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)

    companion object {
        private const val CONSENTS = "/api/v1/me/consents"
    }
}
