package com.learnrun.core.data.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.aggregate.AggregationResultGroupedByDuration
import androidx.health.connect.client.aggregate.AggregationResultGroupedByPeriod
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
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
import com.learnrun.core.domain.watch.HeartRateReading
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.reflect.KClass

class HealthConnectHeartRateReaderTest {
    private val from = Instant.parse("2026-10-23T06:00:00Z")
    private val to = from.plusSeconds(600)

    private fun record(vararg samples: Pair<Long, Long>): HeartRateRecord =
        HeartRateRecord(
            startTime = from.minusSeconds(60),
            startZoneOffset = null,
            endTime = to.plusSeconds(60),
            endZoneOffset = null,
            samples = samples.map { (second, bpm) -> HeartRateRecord.Sample(from.plusSeconds(second), bpm) },
            metadata = Metadata.unknownRecordingMethod(),
        )

    @Test
    fun `페이지가 이어지면 끝까지 읽고 범위 밖 표본은 빼고 시각 순으로 돌려준다`() =
        runTest {
            val client =
                FakeClient(
                    mapOf(
                        null to ReadRecordsResponse(listOf(record(300L to 140L, 700L to 150L)), "next"),
                        "next" to ReadRecordsResponse(listOf(record(-5L to 130L, 120L to 135L)), null),
                    ),
                )

            val readings = HealthConnectHeartRateReader { client }.read(from, to)

            assertEquals(
                listOf(HeartRateReading(from.plusSeconds(120), 135), HeartRateReading(from.plusSeconds(300), 140)),
                readings,
            )
            assertEquals(listOf(null, "next"), client.requestedTokens)
        }

    @Test
    fun `기록이 없으면 빈 목록이다`() =
        runTest {
            val client = FakeClient(mapOf(null to ReadRecordsResponse(emptyList(), null)))

            assertEquals(emptyList<HeartRateReading>(), HealthConnectHeartRateReader { client }.read(from, to))
        }

    /** readRecords만 흉내 낸다. 다른 호출은 이 reader가 쓰지 않는다. */
    private class FakeClient(
        private val pages: Map<String?, ReadRecordsResponse<HeartRateRecord>>,
    ) : HealthConnectClient {
        val requestedTokens = mutableListOf<String?>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>): ReadRecordsResponse<T> {
            requestedTokens += request.pageToken
            return checkNotNull(pages[request.pageToken]) as ReadRecordsResponse<T>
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

        override suspend fun getChangesToken(request: ChangesTokenRequest): String = error("unused")

        override suspend fun getChanges(changesToken: String): ChangesResponse = error("unused")
    }
}
