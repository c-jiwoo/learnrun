package com.learnrun.core.data.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.aggregate.AggregationResultGroupedByDuration
import androidx.health.connect.client.aggregate.AggregationResultGroupedByPeriod
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ChangesResponse
import androidx.health.connect.client.response.InsertRecordsResponse
import androidx.health.connect.client.response.ReadRecordResponse
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.reflect.KClass

class HealthConnectWeightReaderTest {
    private val now = Instant.parse("2026-10-23T06:00:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val seoul = ZoneOffset.ofHours(9)

    private fun record(
        id: String,
        daysAgo: Long,
        kg: Double,
    ) = WeightRecord(now.minusSeconds(daysAgo * 86_400), seoul, Mass.kilograms(kg), Metadata.unknownRecordingMethodWithId(id))

    private fun reading(
        id: String,
        daysAgo: Long,
        kg: Double,
    ) = HealthConnectWeight(id, now.minusSeconds(daysAgo * 86_400), seoul, kg)

    @Test
    fun `토큰이 없으면 새 토큰을 먼저 받고 최근 기간의 기록을 페이지 끝까지 읽는다`() =
        runTest {
            val client =
                FakeClient(
                    pages =
                        mapOf(
                            null to ReadRecordsResponse(listOf(record("a", 1, 70.2)), "p2"),
                            "p2" to ReadRecordsResponse(listOf(record("b", 0, 69.8)), null),
                        ),
                    newToken = "t1",
                )

            val changes = HealthConnectWeightReader({ client }, clock).readSince(null)

            assertEquals(listOf(reading("a", 1, 70.2), reading("b", 0, 69.8)), changes.items)
            assertEquals("t1", changes.nextToken)
            assertEquals(listOf("token", "read:null", "read:p2"), client.calls)
            assertEquals(now.minus(HealthConnectWeightReader.INITIAL_WINDOW), client.readFrom)
        }

    @Test
    fun `토큰이 있으면 변경만 이어 읽고 삭제는 무시하며 같은 원본은 마지막 값만 남긴다`() =
        runTest {
            val client =
                FakeClient(
                    changes =
                        mapOf(
                            "t1" to ChangesResponse(listOf(UpsertionChange(record("a", 1, 70.0)), DeletionChange("x")), "t2", true, false),
                            "t2" to
                                ChangesResponse(
                                    listOf(UpsertionChange(record("a", 1, 70.2)), UpsertionChange(record("b", 0, 69.8))),
                                    "t3",
                                    false,
                                    false,
                                ),
                        ),
                )

            val changes = HealthConnectWeightReader({ client }, clock).readSince("t1")

            assertEquals(listOf(reading("a", 1, 70.2), reading("b", 0, 69.8)), changes.items)
            assertEquals("t3", changes.nextToken)
            assertEquals(listOf("changes:t1", "changes:t2"), client.calls)
        }

    @Test
    fun `토큰이 만료됐으면 처음처럼 다시 읽는다`() =
        runTest {
            val client =
                FakeClient(
                    changes = mapOf("old" to ChangesResponse(emptyList(), "ignored", false, true)),
                    pages = mapOf(null to ReadRecordsResponse(listOf(record("a", 1, 70.2)), null)),
                    newToken = "fresh",
                )

            val changes = HealthConnectWeightReader({ client }, clock).readSince("old")

            assertEquals(listOf(reading("a", 1, 70.2)), changes.items)
            assertEquals("fresh", changes.nextToken)
            assertEquals(listOf("changes:old", "token", "read:null"), client.calls)
        }

    /** readRecords·getChangesToken·getChanges만 흉내 낸다. */
    private class FakeClient(
        private val pages: Map<String?, ReadRecordsResponse<WeightRecord>> = emptyMap(),
        private val changes: Map<String, ChangesResponse> = emptyMap(),
        private val newToken: String = "unused",
    ) : HealthConnectClient {
        val calls = mutableListOf<String>()
        var readFrom: Instant? = null

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>): ReadRecordsResponse<T> {
            calls += "read:${request.pageToken}"
            readFrom = request.timeRangeFilter.startTime
            return checkNotNull(pages[request.pageToken]) as ReadRecordsResponse<T>
        }

        override suspend fun getChangesToken(request: ChangesTokenRequest): String {
            calls += "token"
            return newToken
        }

        override suspend fun getChanges(changesToken: String): ChangesResponse {
            calls += "changes:$changesToken"
            return checkNotNull(changes[changesToken])
        }

        override val permissionController: PermissionController get() = error("unused")

        override suspend fun insertRecords(records: List<Record>): InsertRecordsResponse = error("unused")

        override suspend fun updateRecords(records: List<Record>) = error("unused")

        override suspend fun deleteRecords(
            recordType: KClass<out Record>,
            recordIdsList: List<String>,
            clientRecordIdsList: List<String>,
        ) = error("unused")

        override suspend fun deleteRecords(
            recordType: KClass<out Record>,
            timeRangeFilter: TimeRangeFilter,
        ) = error("unused")

        override suspend fun <T : Record> readRecord(
            recordType: KClass<T>,
            recordId: String,
        ): ReadRecordResponse<T> = error("unused")

        override suspend fun aggregate(request: AggregateRequest): AggregationResult = error("unused")

        override suspend fun aggregateGroupByDuration(request: AggregateGroupByDurationRequest): List<AggregationResultGroupedByDuration> =
            error("unused")

        override suspend fun aggregateGroupByPeriod(request: AggregateGroupByPeriodRequest): List<AggregationResultGroupedByPeriod> =
            error("unused")
    }
}
