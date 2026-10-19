package com.learnrun.run

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.run.RunSamples.batch
import com.learnrun.run.RunSamples.dropFields
import com.learnrun.run.RunSamples.item
import com.learnrun.run.RunSamples.node
import com.learnrun.support.EmbeddedPostgresIntegrationTest
import com.learnrun.support.TestAccount
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.MvcResult
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T106: `POST /me/runs:sync`, `GET /me/runs`를 openapi.yaml 1.1.0과 대조한다(embedded PostgreSQL 16). */
class RunSyncContractTest : EmbeddedPostgresIntegrationTest() {
    @Test
    fun `start부터 judgement까지 영역별로 올리고 결과는 계약 형식이다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()

        val results =
            sync(
                account,
                batch(
                    objectMapper,
                    item(objectMapper, runId, "start", RunSamples.start()),
                    item(objectMapper, runId, "tracking", RunSamples.tracking()),
                    item(objectMapper, runId, "report", RunSamples.report()),
                    item(objectMapper, runId, "judgement", RunSamples.judgement()),
                ),
            )

        assertEquals(listOf("APPLIED", "APPLIED", "APPLIED", "APPLIED"), results.map { it["status"].asText() })
        assertEquals(listOf(1L, 2L, 3L, 4L), results.map { it["revision"].asLong() })
        assertEquals(listOf(1L, 1L, 1L, 1L), results.map { it["sectionRevision"].asLong() })
        assertTrue(results.all { it["entityId"].asText() == runId.toString() && it["error"].isNull })

        val run = json(get(account, RUNS))["items"].single()
        assertEquals(runId.toString(), run["id"].asText())
        assertEquals(account.userId.toString(), run["userId"].asText())
        assertEquals(4, run["revision"].asLong())
        assertEquals(listOf("KNEE"), run["start"]["checkIn"]["painAreas"].map { it.asText() })
        assertEquals("PASSED", run["judgement"]["status"].asText())
    }

    @Test
    fun `GET me runs는 opaque cursor로 최대 limit개씩 주고 마지막 cursor로 증분만 받는다`() {
        val account = createAccount()
        val ids = List(3) { UUID.randomUUID() }
        sync(account, batch(objectMapper, *ids.map { item(objectMapper, it, "start", RunSamples.start()) }.toTypedArray()))

        val first = json(get(account, "$RUNS?limit=2"))
        assertEquals(ids.take(2).map { it.toString() }, first["items"].map { it["id"].asText() })
        assertTrue(first["hasMore"].asBoolean())
        val second = json(get(account, "$RUNS?limit=2&cursor=${first["nextCursor"].asText()}"))
        assertEquals(listOf(ids[2].toString()), second["items"].map { it["id"].asText() })
        assertFalse(second["hasMore"].asBoolean())

        // 다음 증분 조회에는 그 뒤 바뀐 run만 온다.
        val cursor = second["nextCursor"].asText()
        assertTrue(json(get(account, "$RUNS?cursor=$cursor"))["items"].isEmpty)
        sync(account, batch(objectMapper, item(objectMapper, ids[0], "tracking", RunSamples.tracking())))
        val delta = json(get(account, "$RUNS?cursor=$cursor"))
        assertEquals(listOf(ids[0].toString()), delta["items"].map { it["id"].asText() })
        assertEquals(1, delta["items"][0]["sectionRevisions"]["tracking"].asLong())
    }

    @Test
    fun `cursor는 계정 범위이고 limit은 1부터 100까지다`() {
        val account = createAccount()
        val other = createAccount()
        sync(account, batch(objectMapper, item(objectMapper, UUID.randomUUID(), "start", RunSamples.start())))
        val cursor = json(get(account, "$RUNS?limit=1"))["nextCursor"].asText()

        assertTrue(json(get(other, RUNS))["items"].isEmpty)
        assertEquals(400, get(other, "$RUNS?cursor=$cursor").response.status)
        assertEquals(400, get(account, "$RUNS?cursor=not-a-cursor").response.status)
        assertEquals(400, get(account, "$RUNS?limit=101").response.status)
        assertEquals(400, get(account, "$RUNS?limit=0").response.status)
    }

    @Test
    fun `Key Entities에 없는 필드는 payload 안이든 항목이든 400이다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        val start = node(objectMapper, RunSamples.start()).put("shoeBrand", "x")

        val inPayload = post(account, SYNC, batch(objectMapper, item(objectMapper, runId, "start", start)), checkRequest = false)
        assertEquals(400, inPayload.response.status)
        assertEquals("VALIDATION_FAILED", json(inPayload)["error"]["code"].asText())
        assertTrue("items[0].payload.shoeBrand" in json(inPayload)["error"]["details"].toString())

        val inItem = item(objectMapper, runId, "start", RunSamples.start()).put("deviceName", "pixel")
        assertEquals(400, post(account, SYNC, batch(objectMapper, inItem), checkRequest = false).response.status)
        assertEquals(0, count(account))
    }

    @Test
    fun `contractVersion 1_0_0 payload도 받고 1_1_0 필드는 null·빈 목록으로 돌려준다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        val start = node(objectMapper, RunSamples.start()).dropFields("autoPause")
        (start["checkIn"] as ObjectNode).put("painArea", "ANKLE").remove("painAreas")
        val tracking = node(objectMapper, RunSamples.tracking()).dropFields(*RunSamples.TRACKING_1_1_0)
        val report = node(objectMapper, RunSamples.report()).dropFields(*RunSamples.REPORT_1_1_0)

        val results =
            sync(
                account,
                batch(
                    objectMapper,
                    item(objectMapper, runId, "start", start),
                    item(objectMapper, runId, "tracking", tracking),
                    item(objectMapper, runId, "report", report),
                    contractVersion = "1.0.0",
                ),
            )

        assertEquals(listOf("APPLIED", "APPLIED", "APPLIED"), results.map { it["status"].asText() })
        val run = json(get(account, RUNS))["items"].single()
        assertEquals("1.0.0", run["contractVersion"].asText())
        assertEquals(listOf("ANKLE"), run["start"]["checkIn"]["painAreas"].map { it.asText() })
        assertFalse(run["start"].has("autoPause"))
        assertTrue(run["tracking"]["segments"].isEmpty)
        assertTrue(run["tracking"]["completed"].isNull)
        assertTrue(run["report"]["splitPaceCv"].isNull)
    }

    @Test
    fun `지원하지 않는 contractVersion과 100개 초과 batch는 400이다`() {
        val account = createAccount()
        val one = item(objectMapper, UUID.randomUUID(), "start", RunSamples.start())

        assertEquals(400, post(account, SYNC, batch(objectMapper, one, contractVersion = "2.0.0"), checkRequest = false).response.status)
        val many = List(101) { item(objectMapper, UUID.randomUUID(), "start", RunSamples.start()) }
        assertEquals(400, post(account, SYNC, batch(objectMapper, *many.toTypedArray()), checkRequest = false).response.status)
    }

    @Test
    fun `인증 없이 부르면 401이다`() {
        assertEquals(401, get(null, RUNS).response.status)
        val one = item(objectMapper, UUID.randomUUID(), "start", RunSamples.start())
        assertEquals(401, post(null, SYNC, batch(objectMapper, one)).response.status)
    }

    private fun sync(
        account: TestAccount,
        body: ObjectNode,
    ): List<JsonNode> {
        val result = post(account, SYNC, body)
        assertEquals(200, result.response.status, result.response.contentAsString)
        return json(result)["results"].toList()
    }

    private fun count(account: TestAccount): Int =
        jdbc.queryForObject("SELECT count(*) FROM runs WHERE user_id = ?", Int::class.java, account.userId)!!

    private fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)

    companion object {
        private const val SYNC = "/api/v1/me/runs:sync"
        private const val RUNS = "/api/v1/me/runs"
    }
}
