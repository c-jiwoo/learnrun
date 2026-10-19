package com.learnrun.stage

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.stage.FoundationSamples.applied
import com.learnrun.stage.FoundationSamples.awaiting
import com.learnrun.stage.FoundationSamples.firstStage
import com.learnrun.stage.FoundationSamples.measurement
import com.learnrun.stage.FoundationSamples.mutation
import com.learnrun.support.PostgresIntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.MvcResult
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T078: 기반 endpoint를 openapi.yaml 1.1.0과 대조한다. */
class FoundationContractTest : PostgresIntegrationTest() {
    @Test
    fun `GET consent-documents는 인증 없이 종류별 현재 문구를 돌려준다`() {
        val result = get(null, "/api/v1/consent-documents")

        assertEquals(200, result.response.status)
        val docs = json(result)
        assertEquals(listOf("AI_FEEDBACK", "TRAINING"), docs.map { it["kind"].asText() })
        assertEquals(listOf(true, false), docs.map { it["requiredForSignup"].asBoolean() })
        docs.forEach { doc ->
            val text = doc["text"].asText()
            listOf("목적", "항목", "보관 기간", "거부").forEach { assertTrue(it in text, "${doc["kind"]} 문구에 '$it' 고지가 없다") }
        }
    }

    @Test
    fun `GET me foundation은 측정 전 빈 기반 상태를 돌려준다`() {
        val account = createAccount()

        val state = json(get(account, "/api/v1/me/foundation"))

        assertEquals(0, state["revision"].asLong())
        assertTrue(state["stage"].isNull)
        assertTrue(state["measurements"].isEmpty)
    }

    @Test
    fun `인증 없이 me foundation을 부르면 401 오류 형식을 돌려준다`() {
        val result = get(null, "/api/v1/me/foundation")

        assertEquals(401, result.response.status)
        assertEquals("UNAUTHENTICATED", json(result)["error"]["code"].asText())
    }

    @Test
    fun `POST foundation sync는 1_1_0 nullable challengeGoal과 estimatedTargetTimeMs를 왕복한다`() {
        val account = createAccount()
        val runId = insertRun(account.userId)
        val m = measurement(runId, estimatedTargetTimeMs = 1_950_000)
        val ladderId = UUID.randomUUID()
        val reservation = applied(awaiting(m.id), ladderId)
        val body =
            mutation(
                baseRevision = 0,
                stage = firstStage(ladderId, m.id, challengeGoal = null),
                measurements = listOf(m),
                ladderReservations = listOf(reservation),
            )

        val synced = post(account, "/api/v1/me/foundation:sync", body)
        assertEquals(200, synced.response.status, synced.response.contentAsString)

        val state = json(get(account, "/api/v1/me/foundation"))
        assertEquals(1, state["revision"].asLong())
        assertTrue(state["stage"].has("challengeGoal"))
        assertTrue(state["stage"]["challengeGoal"].isNull)
        assertEquals(1_950_000, state["measurements"][0]["estimatedTargetTimeMs"].asLong())
        assertEquals("APPLIED", state["ladderReservations"][0]["status"].asText())
    }

    @Test
    fun `1_0_0 payload처럼 estimatedTargetTimeMs가 없는 측정은 null로 읽는다`() {
        val account = createAccount()
        val runId = insertRun(account.userId)
        val body = objectMapper.valueToTree<ObjectNode>(mutation(0, measurements = listOf(measurement(runId))))
        (body["measurements"][0] as ObjectNode).remove("estimatedTargetTimeMs")

        val result = post(account, "/api/v1/me/foundation:sync", body.toString())

        assertEquals(200, result.response.status, result.response.contentAsString)
        assertTrue(json(result)["measurements"][0]["estimatedTargetTimeMs"].isNull)
    }

    @Test
    fun `Key Entities에 없는 최상위 필드는 400이다`() {
        val account = createAccount()
        val body = objectMapper.valueToTree<ObjectNode>(mutation(0)).put("score", 10)

        val result = post(account, "/api/v1/me/foundation:sync", body.toString(), checkRequest = false)

        assertEquals(400, result.response.status)
        assertEquals("VALIDATION_FAILED", json(result)["error"]["code"].asText())
        assertTrue(contract.validateRequest("POST", "/api/v1/me/foundation:sync", body.toString()).isNotEmpty())
    }

    @Test
    fun `하위 엔티티의 모르는 필드도 400이다`() {
        val account = createAccount()
        val runId = insertRun(account.userId)
        val body = objectMapper.valueToTree<ObjectNode>(mutation(0, measurements = listOf(measurement(runId))))
        (body["measurements"][0] as ObjectNode).put("stars", 3)

        val result = post(account, "/api/v1/me/foundation:sync", body.toString(), checkRequest = false)

        assertEquals(400, result.response.status)
        assertEquals("measurements[0].stars", json(result)["error"]["details"]["path"].asText())
    }

    @Test
    fun `revision 충돌은 409 오류 형식이다`() {
        val account = createAccount()

        val result = post(account, "/api/v1/me/foundation:sync", mutation(baseRevision = 5))

        assertEquals(409, result.response.status)
        assertEquals("REVISION_CONFLICT", json(result)["error"]["code"].asText())
        assertEquals(0, json(result)["error"]["details"]["currentRevision"].asLong())
    }

    private fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)
}
