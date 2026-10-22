package com.learnrun.core.data.feedback

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.UUID

// T016: 010 openapi 앱 endpoint의 경로·메서드와 wire 형식. 반응 PUT은 null도 키로 보낸다.
class FeedbackApiTest {
    private val server = MockWebServer()
    private lateinit var api: FeedbackApi
    private val runId = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001")

    @Before
    fun setUp() {
        server.start()
        api = FeedbackApi.create(server.url("/api/v1/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `피드백 조회는 runId 경로로 GET하고 모르는 상태 값도 그대로 받는다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"SOMETHING_NEW","sentences":[],"displayOnResult":false,
                         "requestedAt":null,"generatedAt":null,"revision":3,"updatedAt":"2026-10-22T06:30:02Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val response = api.getRunFeedback(runId)

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/api/v1/me/runs/$runId/feedback", request.url.encodedPath)
            assertEquals("SOMETHING_NEW", response.body()?.status)
            assertEquals(3L, response.body()?.revision)
            assertEquals(Instant.parse("2026-10-22T06:30:02Z"), response.body()?.updatedAt)
        }

    @Test
    fun `보강 요청은 같은 경로로 POST한다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(202)
                    .body(
                        """
                        {"runId":"$runId","status":"PENDING","sentences":[],"displayOnResult":false,
                         "requestedAt":null,"generatedAt":null,"revision":0,"updatedAt":"2026-10-22T06:30:00Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val response = api.ensureRunFeedback(runId)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/me/runs/$runId/feedback", request.url.encodedPath)
            assertEquals(202, response.code())
        }

    @Test
    fun `반응 PUT은 required 키를 null까지 모두 보낸다`() =
        runTest {
            val mutationId = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001")
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """{"runId":"$runId","resultOpenedAt":"2026-10-22T06:30:00Z","shownOnResultAt":null,"helpfulAt":null}""",
                    ).build(),
            )

            api.putFeedbackReaction(
                runId,
                FeedbackReactionPutDto(mutationId, Instant.parse("2026-10-22T06:30:00Z"), null, null),
            )

            val request = server.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/api/v1/me/runs/$runId/feedback/reaction", request.url.encodedPath)
            val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals(setOf("mutationId", "resultOpenedAt", "shownOnResultAt", "helpfulAt"), body.keys)
            assertEquals("null", body["shownOnResultAt"].toString())
        }

    @Test
    fun `증분 조회는 cursor와 limit을 query로 보낸다`() =
        runTest {
            server.enqueue(MockResponse.Builder().body("""{"items":[],"nextCursor":"c-2","hasMore":false}""").build())

            val response = api.listFeedbackChanges("c-1")

            val request = server.takeRequest()
            assertEquals("/api/v1/me/feedback", request.url.encodedPath)
            assertEquals("c-1", request.url.queryParameter("cursor"))
            assertEquals("100", request.url.queryParameter("limit"))
            assertTrue(response.body()?.items?.isEmpty() == true)
            assertEquals("c-2", response.body()?.nextCursor)
        }
}
