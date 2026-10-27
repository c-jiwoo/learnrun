package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.records.DailyWeight
import com.learnrun.core.domain.records.DailyWeightSelector
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecord
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.records.WeightRecordSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * 002 체중 저장 경로를 검증할 011 [WeightRecordRepository] 대역(T091).
 * `addManual` 호출과 `entryPoint`를 [manualCalls]에 남기고, [failure]를 넣으면 기록하지 않고 그 오류를 돌려준다.
 * [onAddManual]은 호출 순간의 상태(예: Room 트랜잭션 안인지)를 테스트가 확인할 때 쓴다.
 */
class FakeWeightRecordRepository(
    private val userId: Id = Id(UUID.fromString("00000000-0000-4000-8000-000000000011")),
) : WeightRecordRepository {
    data class ManualCall(
        val input: ManualWeightInput,
        val entryPoint: WeightEntryPoint,
    )

    private val records = MutableStateFlow<List<WeightRecord>>(emptyList())
    private val calls = mutableListOf<ManualCall>()

    val manualCalls: List<ManualCall> get() = calls.toList()

    /** null이 아니면 다음 `addManual`부터 이 오류로 실패한다. */
    var failure: DomainError? = null

    var onAddManual: (suspend (ManualCall) -> Unit)? = null

    override fun observeAll(): Flow<List<WeightRecord>> = records

    override fun observeDaily(range: LocalDateRange): Flow<List<DailyWeight>> =
        records.map { all -> DailyWeightSelector.select(all).filter { it.localDate >= range.from && it.localDate <= range.to } }

    override fun observeLatest(): Flow<WeightRecord?> = records.map { all -> all.maxByOrNull { it.measuredAt } }

    override suspend fun addManual(
        input: ManualWeightInput,
        entryPoint: WeightEntryPoint,
    ): DomainResult<WeightRecord> {
        val call = ManualCall(input, entryPoint)
        calls += call
        onAddManual?.invoke(call)
        failure?.let { return DomainResult.Failure(it) }
        val record = record(input, entryPoint)
        records.value = records.value + record
        return DomainResult.Success(record)
    }

    override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult> =
        DomainResult.Success(HcImportResult(imported = 0, skippedDuplicate = 0, skippedOutOfRange = 0))

    private fun record(
        input: ManualWeightInput,
        entryPoint: WeightEntryPoint,
    ): WeightRecord =
        WeightRecord(
            id = Id(UUID.randomUUID()),
            userId = userId,
            measuredAt = input.measuredAt,
            zoneId = input.zoneId,
            localDate = input.measuredAt.atZone(input.zoneId).toLocalDate(),
            weightKg = input.weightKg,
            source = WeightRecordSource.MANUAL,
            entryPoint = entryPoint,
            externalRecordId = null,
            createdAt = input.measuredAt,
            revision = null,
            updatedAt = null,
            changeSeq = null,
            syncState = SyncState.PENDING,
        )
}
