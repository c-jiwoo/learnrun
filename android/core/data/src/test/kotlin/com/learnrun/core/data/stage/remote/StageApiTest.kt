package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.ZoneOffset
import java.util.UUID

class StageApiTest {
    private val json = NetworkJson.json
    private val fixtures = StageRemoteFixtures

    @Test
    fun `four endpoints use bare items outer mutation and flattened responses`() =
        runTest {
            MockWebServer().use { server ->
                server.start()
                val api = StageApi.create(server.url("/api/v1/").toString(), OkHttpClient())
                val creates = listOf("DURATION", "DISTANCE", "RECORD").map { fixtures.ladder(it) }
                val mutation = UUID.randomUUID()
                val results =
                    creates.map {
                        BatchItemResultDto(mutation, it.id, "APPLIED", 1, null, fixtures.now, null)
                    }
                server.enqueue(MockResponse.Builder().body(json.encodeToString(BatchResultDto(results))).build())
                assertEquals(results, api.syncLadders(StageLadderBatchDto(mutation, creates)).body()?.results)
                val post = server.takeRequest()
                assertEquals("POST", post.method)
                assertEquals("/api/v1/me/stage-ladders:sync", post.url.encodedPath)
                val body = json.parseToJsonElement(requireNotNull(post.body).utf8()).jsonObject
                assertEquals(setOf("mutationId", "items"), body.keys)
                assertEquals(3, body.getValue("items").jsonArray.size)
                body.getValue("items").jsonArray.forEach {
                    val item = it.jsonObject
                    assertFalse("mutationId" in item || "userId" in item || "revision" in item || "updatedAt" in item)
                    assertEquals(JsonNull, item["goalChangeReservationId"])
                    assertEquals(JsonNull, item["basisRunId"])
                    assertFalse("profileChangeId" in item || "appliedProfileGoal" in item)
                }
                val rows = creates.map { it.withMetadata(fixtures.user, 7, fixtures.now) }
                server.enqueue(MockResponse.Builder().body(json.encodeToString(StageLadderPageDto(rows))).build())
                val listed = requireNotNull(api.listLadders().body()).items
                val ladderGet = server.takeRequest()
                assertEquals("GET", ladderGet.method)
                assertEquals("/api/v1/me/stage-ladders", ladderGet.url.encodedPath)
                assertEquals(creates, listed.map { it.toCreateDto() })
                assertTrue(listed.all { it.toDomain(fixtures.user) is DomainResult.Success })

                val guide = fixtures.guide(List(4) { UUID.randomUUID() })
                server.enqueue(MockResponse.Builder().body(json.encodeToString(BatchResultDto(emptyList()))).build())
                api.syncWeeklyGuides(WeeklyRunGuideBatchDto(mutation, listOf(guide)))
                val guidePost = server.takeRequest()
                assertEquals("POST", guidePost.method)
                assertEquals("/api/v1/me/weekly-run-guides:sync", guidePost.url.encodedPath)
                val guideBody = json.parseToJsonElement(requireNotNull(guidePost.body).utf8()).jsonObject
                assertEquals(setOf("mutationId", "items"), guideBody.keys)
                assertFalse(
                    "completedRuns" in
                        guideBody
                            .getValue("items")
                            .jsonArray
                            .single()
                            .jsonObject,
                )
                val response = guide.withMetadata(fixtures.now, 2, fixtures.now)
                server.enqueue(MockResponse.Builder().body(json.encodeToString(WeeklyRunGuidePageDto(listOf(response)))).build())
                val weekly = requireNotNull(api.listWeeklyGuides(fixtures.week, fixtures.week).body()).items.single()
                val get = server.takeRequest()
                assertEquals("GET", get.method)
                assertEquals("/api/v1/me/weekly-run-guides", get.url.encodedPath)
                assertEquals(fixtures.week.toString(), get.url.queryParameter("from"))
                assertEquals(fixtures.week.toString(), get.url.queryParameter("to"))
                val mapped = weekly.toDomain(fixtures.user) as DomainResult.Success
                assertEquals(4, mapped.value.completedRuns)
                assertEquals(
                    guide.recognizedRunIds.toSet(),
                    mapped.value
                        .toUpsertDto()
                        .recognizedRunIds
                        .toSet(),
                )
            }
        }

    @Test
    fun `profile change basis preserves frozen unset goal and sends no reservation`() {
        val item =
            fixtures.ladder("DISTANCE").copy(
                source = "GOAL_CHANGE",
                ladderReservationId = null,
                basisMeasurementId = null,
                basisRunId = UUID.randomUUID(),
                profileChangeId = UUID.randomUUID(),
                appliedProfileGoal = AppliedProfileGoalDto("DISTANCE", null, null),
                firstStageNumber = 7,
                maxStageNumber = 36,
            )
        val wire = json.parseToJsonElement(json.encodeToString(item)).jsonObject
        assertEquals(JsonNull, wire["ladderReservationId"])
        assertEquals(JsonNull, wire["goalChangeReservationId"])
        assertEquals(JsonNull, wire.getValue("appliedProfileGoal").jsonObject["goal"])
        val mapped = item.withMetadata(fixtures.user, 3, fixtures.now).toDomain(fixtures.user) as DomainResult.Success
        assertEquals(item, mapped.value.toCreateDto())
    }

    @Test
    fun `journey fields round trip and stage-1_x ladders keep them empty`() {
        val clock = FixedClock(fixtures.now, ZoneOffset.UTC)
        val ladder =
            SampleRunGenerator
                .generate(SampleScenario.STAGE_FIRST_JOURNEY_REDUCE, 85, clock, fixtures.user)
                .stageLadders
                .single()
        val item = ladder.toCreateDto()
        val wire = json.parseToJsonElement(json.encodeToString(item)).jsonObject
        assertEquals(JsonPrimitive(ladder.journeyId.toString()), wire["journeyId"])
        assertEquals(JsonPrimitive(1), wire["journeyIndex"])
        assertEquals(JsonPrimitive("REDUCE"), wire["kind"])
        assertEquals(JsonNull, wire["fixedDurationMs"])
        assertEquals(JsonNull, wire["previousLadderId"])
        assertEquals(JsonPrimitive(false), wire["intermediateGoal"])
        assertEquals(JsonPrimitive(ladder.firstGap!!), wire["firstGap"])
        val mapped = item.withMetadata(fixtures.user, ladder.revision, ladder.updatedAt).toDomain(fixtures.user)
        assertEquals(DomainResult.Success(ladder), mapped)
        val unknownKind = item.copy(kind = "NEW_KIND").withMetadata(fixtures.user, 1, fixtures.now)
        assertTrue(unknownKind.toDomain(fixtures.user) is DomainResult.Failure)

        // stage-1.x 사다리는 서버가 intermediateGoal false로 준다. 도메인에서는 다른 여정 필드처럼 null이다.
        val legacy = fixtures.ladder().withMetadata(fixtures.user, 1, fixtures.now)
        val legacyWire = json.parseToJsonElement(json.encodeToString(legacy)).jsonObject
        for (key in listOf("journeyId", "journeyIndex", "kind", "journeyGoal", "startVdot", "firstGap")) {
            assertEquals(JsonNull, legacyWire[key], key)
        }
        val restored = (legacy.toDomain(fixtures.user) as DomainResult.Success).value
        assertFalse(restored.isJourney)
        assertEquals(null, restored.intermediateGoal)
        assertEquals(legacy.toCreateDto(), restored.toCreateDto())
        assertTrue(legacy.copy(intermediateGoal = true).toDomain(fixtures.user) is DomainResult.Failure)
    }

    @Test
    fun `mapping rejects foreign owner unknown codes malformed required data and inconsistent completion`() {
        val row = fixtures.ladder().withMetadata(fixtures.user, 1, fixtures.now)
        assertTrue(row.toDomain(Id(UUID.randomUUID())) is DomainResult.Failure)
        assertTrue(row.copy(axis = "NEW_AXIS").toDomain(fixtures.user) is DomainResult.Failure)
        assertTrue(row.copy(source = "NEW_SOURCE").toDomain(fixtures.user) is DomainResult.Failure)
        assertTrue(row.copy(axis = "WEIGHT").toDomain(fixtures.user) is DomainResult.Failure)
        val encoded = json.parseToJsonElement(json.encodeToString(row)).jsonObject
        assertThrows<SerializationException> {
            json.decodeFromString<StageLadderDto>(
                kotlinx.serialization.json
                    .JsonObject(encoded - "basisRunId")
                    .toString(),
            )
        }
        val guide = fixtures.guide().withMetadata(fixtures.now, 1, fixtures.now)
        assertTrue(guide.copy(completedRuns = 1).toDomain(fixtures.user) is DomainResult.Failure)
        assertTrue(guide.copy(slotKinds = listOf("MAINTENANCE", "NEW_KIND", "CHALLENGE")).toDomain(fixtures.user) is DomainResult.Failure)
        assertTrue(guide.copy(zoneId = "unknown/zone").toDomain(fixtures.user) is DomainResult.Failure)
    }

    @Test
    fun `http conflict remains available to caller`() =
        runTest {
            MockWebServer().use { server ->
                server.start()
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(409)
                        .body("""{"error":{"code":"MUTATION_CONFLICT"}}""")
                        .build(),
                )
                val api = StageApi.create(server.url("/api/v1/").toString(), OkHttpClient())
                val response = api.syncLadders(StageLadderBatchDto(UUID.randomUUID(), listOf(fixtures.ladder())))
                assertEquals(409, response.code())
                assertTrue(requireNotNull(response.errorBody()).string().contains("MUTATION_CONFLICT"))
            }
        }
}
