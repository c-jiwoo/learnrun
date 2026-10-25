package com.learnrun.core.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.learnrun.core.data.watch.HeartRateHistory
import com.learnrun.core.domain.watch.HeartRateReading
import java.time.Instant

/**
 * 종료 기록의 심박 공백을 채울 Health Connect 심박(013 contracts/health-connect.md 2절).
 * 삼성 헬스 등이 넘긴 심박 기록의 표본을 시각 그대로 읽는다. 페이지가 이어지면 끝까지 읽고 범위 밖 표본은 뺀다.
 * 권한·가용성 확인은 호출하는 쪽이 먼저 한다.
 */
class HealthConnectHeartRateReader(
    clientFactory: () -> HealthConnectClient,
) : HeartRateHistory {
    constructor(context: Context) : this({ HealthConnectClient.getOrCreate(context.applicationContext) })

    private val client by lazy(clientFactory)

    override suspend fun read(
        from: Instant,
        to: Instant,
    ): List<HeartRateReading> {
        val readings = mutableListOf<HeartRateReading>()
        var pageToken: String? = null
        do {
            val response =
                client.readRecords(
                    ReadRecordsRequest(HeartRateRecord::class, TimeRangeFilter.between(from, to), pageToken = pageToken),
                )
            response.records.forEach { record ->
                record.samples
                    .filter { it.time in from..to }
                    .mapTo(readings) { HeartRateReading(it.time, it.beatsPerMinute.toInt()) }
            }
            pageToken = response.pageToken
        } while (pageToken != null)
        return readings.sortedBy { it.at }
    }
}
