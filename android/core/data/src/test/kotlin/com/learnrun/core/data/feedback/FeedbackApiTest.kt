package com.learnrun.core.data.feedback

import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.RecommendationReasonText
import com.learnrun.core.domain.port.ReportSections
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun `세 칸 응답은 형식 버전과 칸을 받아 Room과 도메인으로 옮긴다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":[],"formatVersion":"SECTIONS_V1",
                         "sections":{"good":"끝까지 완주했어요.","shortfall":"이번엔 크게 아쉬운 점이 없었어요.",
                         "next":"다음에도 이렇게 달려 봐요."},
                         "displayOnResult":true,"requestedAt":"2026-10-22T06:30:00Z","generatedAt":"2026-10-22T06:30:05Z",
                         "revision":2,"updatedAt":"2026-10-22T06:30:05Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val dto = api.getRunFeedback(runId).body()!!
            val entity = dto.toEntity()!!
            val view = toView(entity, null) as FeedbackView.Ready

            val sections = ReportSections("끝까지 완주했어요.", "이번엔 크게 아쉬운 점이 없었어요.", "다음에도 이렇게 달려 봐요.")
            assertEquals("SECTIONS_V1", dto.formatVersion)
            assertEquals(FeedbackFormatCode.SECTIONS_V1, entity.formatVersion)
            assertEquals(sections, entity.sections)
            assertEquals(sections, view.sections)
            assertEquals(emptyList<String>(), view.sentences)
        }

    @Test
    fun `추천 이유는 basis와 함께 Room과 도메인으로 옮기고 감춘 결과에는 남기지 않는다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":[],"formatVersion":"SECTIONS_V1",
                         "sections":{"good":"a","shortfall":"b","next":"c"},
                         "recommendationReason":{"text":"체감 강도가 높았어요.",
                           "basis":{"kind":"MAINTENANCE","reasons":["RPE_HIGH","BELOW_THRESHOLD"]}},
                         "displayOnResult":true,"requestedAt":"2026-10-22T06:30:00Z","generatedAt":"2026-10-22T06:30:05Z",
                         "revision":2,"updatedAt":"2026-10-22T06:30:05Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val dto = api.getRunFeedback(runId).body()!!
            val entity = dto.toEntity()!!
            val view = toView(entity, null) as FeedbackView.Ready

            assertEquals("RPE_HIGH,BELOW_THRESHOLD", entity.recommendationBasisReasons)
            assertEquals(
                RecommendationReasonText("체감 강도가 높았어요.", RecommendationKind.MAINTENANCE, setOf("RPE_HIGH", "BELOW_THRESHOLD")),
                view.recommendationReason,
            )
            assertNull(dto.copy(status = "HIDDEN").toEntity()!!.recommendationReason)
            assertNull(dto.copy(recommendationReason = null).toEntity()!!.recommendationReason)
            assertNull(entity.recommendationBasisLevelStage)
        }

    @Test
    fun `결과 수준 안내 이유는 안내 단계까지 Room과 도메인으로 옮긴다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":[],"formatVersion":"SECTIONS_V1",
                         "sections":{"good":"a","shortfall":"b","next":"c"},
                         "recommendationReason":{"text":"오늘 4.32km로 7단계 목표 4.30km를 넘었어요.",
                           "basis":{"kind":"MAINTENANCE","reasons":["NOT_CHALLENGE"],"levelStageNumber":7}},
                         "displayOnResult":true,"requestedAt":"2026-10-22T06:30:00Z","generatedAt":"2026-10-22T06:30:05Z",
                         "revision":2,"updatedAt":"2026-10-22T06:30:05Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val entity = api.getRunFeedback(runId).body()!!.toEntity()!!
            val view = toView(entity, null) as FeedbackView.Ready

            assertEquals(7, entity.recommendationBasisLevelStage)
            assertEquals(7, view.recommendationReason?.basisLevelStage)
        }

    @Test
    fun `첫 측정 배치 요약 표시는 Room과 도메인으로 옮기고 키가 없는 구 서버 응답은 false다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":[],"formatVersion":"SECTIONS_V1",
                         "sections":{"good":"a","shortfall":"b","next":"c"},"placement":true,
                         "displayOnResult":true,"requestedAt":"2026-10-22T06:30:00Z","generatedAt":"2026-10-22T06:30:05Z",
                         "revision":2,"updatedAt":"2026-10-22T06:30:05Z"}
                        """.trimIndent(),
                    ).build(),
            )
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":[],"formatVersion":"SECTIONS_V1",
                         "sections":{"good":"a","shortfall":"b","next":"c"},
                         "displayOnResult":true,"requestedAt":"2026-10-22T06:30:00Z","generatedAt":"2026-10-22T06:30:05Z",
                         "revision":3,"updatedAt":"2026-10-22T06:30:06Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val placed = api.getRunFeedback(runId).body()!!.toEntity()!!
            val legacy = api.getRunFeedback(runId).body()!!.toEntity()!!

            assertTrue(placed.placement)
            assertTrue((toView(placed, null) as FeedbackView.Ready).placement)
            assertFalse(legacy.placement)
            assertFalse((toView(legacy, null) as FeedbackView.Ready).placement)
        }

    @Test
    fun `형식 필드가 없는 구 서버 응답과 문장형 응답은 SENTENCES_V1이고 칸이 없다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":["오늘 잘 달렸어요."],"displayOnResult":true,
                         "requestedAt":null,"generatedAt":"2026-10-22T06:30:05Z","revision":1,"updatedAt":"2026-10-22T06:30:05Z"}
                        """.trimIndent(),
                    ).build(),
            )
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"runId":"$runId","status":"GENERATED","sentences":["오늘 잘 달렸어요."],"formatVersion":"SENTENCES_V1",
                         "sections":null,"displayOnResult":true,"requestedAt":null,"generatedAt":"2026-10-22T06:30:05Z",
                         "revision":1,"updatedAt":"2026-10-22T06:30:05Z"}
                        """.trimIndent(),
                    ).build(),
            )

            val legacy = api.getRunFeedback(runId).body()!!
            val current = api.getRunFeedback(runId).body()!!

            for (dto in listOf(legacy, current)) {
                assertEquals("SENTENCES_V1", dto.formatVersion)
                assertNull(dto.sections)
                val entity = dto.toEntity()!!
                assertEquals(FeedbackFormatCode.SENTENCES_V1, entity.formatVersion)
                assertNull(entity.sections)
                val view = toView(entity, null) as FeedbackView.Ready
                assertEquals(listOf("오늘 잘 달렸어요."), view.sentences)
                assertNull(view.sections)
            }
        }

    @Test
    fun `감춘 세 칸 결과는 칸을 저장하지 않고 모르는 형식 버전은 저장하지 않는다`() {
        val hidden =
            FeedbackViewDto(
                runId,
                "HIDDEN",
                emptyList(),
                false,
                null,
                null,
                3,
                Instant.parse("2026-10-22T06:31:00Z"),
                formatVersion = "SECTIONS_V1",
                sections = ReportSectionsDto("a", "b", "c"),
            )

        assertNull(hidden.toEntity()!!.sections)
        assertEquals(FeedbackFormatCode.SECTIONS_V1, hidden.toEntity()!!.formatVersion)
        assertNull(hidden.copy(status = "GENERATED", formatVersion = "SECTIONS_V2").toEntity())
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
