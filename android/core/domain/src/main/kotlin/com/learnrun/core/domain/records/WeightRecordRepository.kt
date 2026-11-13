package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import kotlinx.coroutines.flow.Flow

/** 002·011·013 체중 쓰기의 공통 port. 원본·outbox·프로필 반영은 data의 한 트랜잭션으로 처리한다. */
interface WeightRecordRepository {
    fun observeAll(): Flow<List<WeightRecord>>

    fun observeDaily(range: LocalDateRange): Flow<List<DailyWeight>>

    fun observeLatest(): Flow<WeightRecord?>

    /** 30~200kg·0.1kg 단위, entryPoint는 ONBOARDING·GOAL_CHANGE·RECORDS·PROFILE만 허용한다. */
    suspend fun addManual(
        input: ManualWeightInput,
        entryPoint: WeightEntryPoint,
    ): DomainResult<WeightRecord>

    /** 범위 밖 값과 중복은 저장하지 않고 각각 건너뛴 수를 반환한다. */
    suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult>
}
