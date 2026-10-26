package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import java.time.Instant
import java.time.ZoneOffset

/**
 * 011 체중 기록 port(011 contracts/android-records.md "체중 기록 쓰기 규칙"). 체중 쓰기의 유일한 원본이다.
 *
 * 013 US4가 Health Connect 쓰기 부분만 먼저 둔다. 011 Foundational(T005)이 `observeAll`·`observeDaily`·`observeLatest`·`addManual`을
 * 같은 인터페이스에 더하고 Room 구현을 바인딩한다. 그 전까지 013은 [upsertFromHealthConnect]만 부르고 프로필 현재 체중을 직접 바꾸지 않는다.
 */
interface WeightRecordRepository {
    /**
     * Health Connect 체중을 넣는다. 같은 [HealthConnectWeight.externalRecordId]는 건너뛰고(013 FR-029), 30~200kg 밖은 세기만 한다(FR-030).
     * 구현은 같은 트랜잭션에서 `CurrentWeightPolicy`(같은 날 직접 입력 우선)로 001 프로필 현재 체중을 맞춘다(FR-028).
     */
    suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult>
}

/** Health Connect 체중 원본 하나(011 data-model 1절). [zoneOffset]이 없으면 구현이 기기 시간대로 날짜를 정한다. */
data class HealthConnectWeight(
    val externalRecordId: String,
    val measuredAt: Instant,
    val zoneOffset: ZoneOffset?,
    val weightKg: Double,
)

data class HcImportResult(
    val imported: Int,
    val skippedDuplicate: Int,
    val skippedOutOfRange: Int,
)
