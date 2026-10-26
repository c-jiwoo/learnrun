package com.learnrun.core.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.records.HealthConnectWeight
import java.time.Duration

/** 마지막 동기화 토큰 이후의 Health Connect 체중. [nextToken]은 이번 결과를 반영한 뒤 저장한다. */
data class WeightChanges(
    val items: List<HealthConnectWeight>,
    val nextToken: String,
)

/** Health Connect 체중 변경 읽기 경계. 테스트는 대역을 쓴다. */
interface HealthWeightChangesReader {
    suspend fun readSince(token: String?): WeightChanges
}

/**
 * Health Connect 체중을 마지막 동기화 토큰 이후만 읽는다(013 US4, T028, contracts/health-connect.md 3절).
 *
 * - 토큰이 없으면(처음, 계정 전환) 새 토큰을 먼저 받은 뒤 최근 [initialWindow]의 기록을 읽는다. 토큰을 먼저 받아 그 사이 생긴 변경을 놓치지 않는다.
 * - 토큰이 만료됐으면 같은 방식으로 다시 시작한다. 같은 원본은 [WeightRecordRepository]가 `externalRecordId`로 거른다.
 * - 삭제 변경은 쓰지 않는다. 011 체중 기록은 append-only다.
 * - 권한·가용성 확인은 호출하는 쪽이 먼저 한다.
 */
class HealthConnectWeightReader(
    clientFactory: () -> HealthConnectClient,
    private val clock: Clock,
    private val initialWindow: Duration = INITIAL_WINDOW,
) : HealthWeightChangesReader {
    constructor(context: Context, clock: Clock) : this({ HealthConnectClient.getOrCreate(context.applicationContext) }, clock)

    private val client by lazy(clientFactory)

    override suspend fun readSince(token: String?): WeightChanges {
        if (token == null) return readInitial()
        val records = mutableListOf<WeightRecord>()
        var next: String = token
        do {
            val response = client.getChanges(next)
            if (response.changesTokenExpired) return readInitial()
            response.changes.forEach { change ->
                if (change is UpsertionChange) (change.record as? WeightRecord)?.let { records += it }
            }
            next = response.nextChangesToken
        } while (response.hasMore)
        return WeightChanges(records.toReadings(), next)
    }

    private suspend fun readInitial(): WeightChanges {
        val next = client.getChangesToken(ChangesTokenRequest(setOf(WeightRecord::class)))
        val now = clock.now()
        val records = mutableListOf<WeightRecord>()
        var pageToken: String? = null
        do {
            val response =
                client.readRecords(
                    ReadRecordsRequest(WeightRecord::class, TimeRangeFilter.between(now.minus(initialWindow), now), pageToken = pageToken),
                )
            records += response.records
            pageToken = response.pageToken
        } while (pageToken != null)
        return WeightChanges(records.toReadings(), next)
    }

    /** 같은 원본이 한 번에 여러 번 오면 마지막 값만 남긴다. */
    private fun List<WeightRecord>.toReadings(): List<HealthConnectWeight> =
        associateBy { it.metadata.id }
            .values
            .map { HealthConnectWeight(it.metadata.id, it.time, it.zoneOffset, it.weight.inKilograms) }
            .sortedBy { it.measuredAt }

    companion object {
        /** 토큰이 없을 때 거슬러 읽는 기간(초안 값). */
        val INITIAL_WINDOW: Duration = Duration.ofDays(30)
    }
}
