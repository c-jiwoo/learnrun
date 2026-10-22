package com.learnrun.core.data.elevation

import com.learnrun.core.data.elevation.remote.ElevationApi
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSample
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

// T040: 서버 DEM 조회(contracts/openapi.yaml lookupElevation, gap-elevation.md).
class ElevationRepositoryImplTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T06:00:00Z"), ZoneOffset.UTC)
    private val server = MockWebServer()
    private lateinit var repository: ElevationRepositoryImpl

    private val samples =
        listOf(
            ElevationSample(0.0, 37.5665, 126.978),
            ElevationSample(10.0, 37.56659, 126.978),
            ElevationSample(20.0, 37.56668, 126.978),
        )

    @BeforeEach
    fun setUp() {
        server.start()
        val api = ElevationApi.create(server.url("/api/v1/").toString(), OkHttpClient())
        repository = ElevationRepositoryImpl(api, clock)
    }

    @AfterEach
    fun tearDown() = server.close()

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse
        .Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

    private val unavailable = DomainResult.Failure(DomainError.Unavailable())

    @Test
    fun `점을 입력 순서대로 보내고 응답 고도를 누적 거리에 붙인다`() =
        runBlocking {
            server.enqueue(json(200, """{"dataset":"copernicus-glo30","elevationsMeters":[31.5,null,32.25]}"""))

            val result = repository.lookup(samples) as DomainResult.Success

            assertEquals("copernicus-glo30", result.value.dataset)
            assertEquals(
                listOf(ElevationPoint(0.0, 31.5), ElevationPoint(10.0, null), ElevationPoint(20.0, 32.25)),
                result.value.points,
            )
            assertEquals(clock.now(), result.value.fetchedAt)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/elevation:lookup", request.url.encodedPath)
            val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            // runId·시각·누적 거리는 보내지 않는다(LatLng만).
            assertEquals(setOf("points"), body.keys)
            val points = body.getValue("points").jsonArray.map { it.jsonObject }
            assertEquals(samples.map { it.latitude }, points.map { it.getValue("latitude").jsonPrimitive.double })
            assertEquals(samples.map { it.longitude }, points.map { it.getValue("longitude").jsonPrimitive.double })
            assertTrue(points.all { it.keys == setOf("latitude", "longitude") })
        }

    @Test
    fun `타일 미설정 503 ELEVATION_UNAVAILABLE은 Unavailable이다`() =
        runBlocking {
            server.enqueue(
                json(503, """{"error":{"code":"ELEVATION_UNAVAILABLE","message":"x","traceId":"t","details":{}}}"""),
            )

            assertEquals(unavailable, repository.lookup(samples))
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `다른 오류 응답도 재시도 없이 Unavailable이다`() =
        runBlocking {
            server.enqueue(json(500, """{"error":{"code":"INTERNAL","message":"x","traceId":"t","details":{}}}"""))
            server.enqueue(json(400, """{"error":{"code":"VALIDATION_FAILED","message":"x","traceId":"t","details":{}}}"""))

            assertEquals(unavailable, repository.lookup(samples))
            assertEquals(unavailable, repository.lookup(samples))
            assertEquals(2, server.requestCount)
        }

    @Test
    fun `값이 모두 null인 응답은 조회 실패와 같다`() =
        runBlocking {
            server.enqueue(json(200, """{"dataset":"copernicus-glo30","elevationsMeters":[null,null,null]}"""))

            assertEquals(unavailable, repository.lookup(samples))
        }

    @Test
    fun `응답 길이가 요청과 다르면 Unavailable이다`() =
        runBlocking {
            server.enqueue(json(200, """{"dataset":"copernicus-glo30","elevationsMeters":[1.0,2.0]}"""))

            assertEquals(unavailable, repository.lookup(samples))
        }

    @Test
    fun `1_5초 안에 답이 없으면 Unavailable이다`() =
        runBlocking {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .headersDelay(3, TimeUnit.SECONDS)
                    .body("""{"dataset":"copernicus-glo30","elevationsMeters":[1.0,2.0,3.0]}""")
                    .build(),
            )

            val startedAt = System.nanoTime()
            val result = repository.lookup(samples)
            val tookMs = (System.nanoTime() - startedAt) / 1_000_000

            assertEquals(unavailable, result)
            assertTrue(tookMs in ElevationRepository.TIMEOUT_MS..2_900, "took ${tookMs}ms")
        }

    @Test
    fun `연결이 끊기면 Unavailable이다`() =
        runBlocking {
            server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())

            assertEquals(unavailable, repository.lookup(samples))
        }

    @Test
    fun `빈 표본은 보내지 않는다`() =
        runBlocking {
            val result = repository.lookup(emptyList())

            assertTrue(result is DomainResult.Failure)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun `4,000점을 넘는 표본은 솎아서 4,000점만 보낸다`() =
        runBlocking {
            val many = List(4_500) { ElevationSample(it * 10.0, 37.5 + it * 1e-5, 127.0) }
            val values = List(ElevationRepository.MAX_SAMPLES) { "1.0" }.joinToString(",")
            server.enqueue(json(200, """{"dataset":"copernicus-glo30","elevationsMeters":[$values]}"""))

            val result = repository.lookup(many) as DomainResult.Success

            assertEquals(ElevationRepository.MAX_SAMPLES, result.value.points.size)
            assertEquals(
                0.0,
                result.value.points
                    .first()
                    .distanceMeters,
            )
            assertEquals(
                44_990.0,
                result.value.points
                    .last()
                    .distanceMeters,
            )
            val sent =
                Json
                    .parseToJsonElement(server.takeRequest().body!!.utf8())
                    .jsonObject
                    .getValue("points")
                    .jsonArray
            assertEquals(ElevationRepository.MAX_SAMPLES, sent.size)
        }
}
