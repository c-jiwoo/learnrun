package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/** 원본·두 outbox·프로필 변경은 항상 같은 계정 Room 트랜잭션에 쓴다. */
class WeightRecordRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val clock: Clock,
        private val ids: IdGenerator,
        private val scheduler: com.learnrun.core.data.sync.SyncScheduler? = null,
    ) : WeightRecordRepository {
        override fun observeAll(): Flow<List<WeightRecord>> =
            databases
                .observeAccount(flowOf(emptyList())) { db, userId ->
                    db.weightRecordDao().observeAll(userId.toString()).map { rows -> rows.map { it.toDomain() } }
                }.distinctUntilChanged()

        override fun observeDaily(range: LocalDateRange): Flow<List<DailyWeight>> =
            observeAll()
                .map { records ->
                    DailyWeightSelector.select(records).filter { it.localDate >= range.from && it.localDate <= range.to }
                }.distinctUntilChanged()

        override fun observeLatest(): Flow<WeightRecord?> =
            observeAll()
                .map { records ->
                    val representativeId = DailyWeightSelector.select(records).lastOrNull()?.recordId
                    records.firstOrNull { it.id == representativeId }
                }.distinctUntilChanged()

        override suspend fun addManual(
            input: ManualWeightInput,
            entryPoint: WeightEntryPoint,
        ): DomainResult<WeightRecord> =
            databases.write { db, userId ->
                if (entryPoint !in MANUAL_ENTRY_POINTS) return@write validationFailure(ValidationCodes.NOT_ALLOWED, "entryPoint")
                if (!input.weightKg.isFinite()) return@write validationFailure(ValidationCodes.NOT_FINITE, "weightKg")
                if (input.weightKg !in WEIGHT_RANGE) return@write validationFailure(ValidationCodes.OUT_OF_RANGE, "weightKg")
                if (BigDecimal.valueOf(input.weightKg).stripTrailingZeros().scale() > 1) {
                    return@write validationFailure(ValidationCodes.INVALID_FORMAT, "weightKg")
                }
                if (input.measuredAt.isAfter(clock.now().plusSeconds(300))) {
                    return@write validationFailure(ValidationCodes.OUT_OF_RANGE, "measuredAt")
                }
                val opened = databases.current.value ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (opened.database !== db || opened.userId != userId) {
                    return@write DomainResult.Failure(DomainError.Unauthenticated)
                }
                val result =
                    databases.withOpened(opened) {
                        db.withTransaction {
                            val record =
                                newRecord(
                                    userId,
                                    input.measuredAt,
                                    input.zoneId,
                                    input.weightKg,
                                    WeightRecordSource.MANUAL,
                                    entryPoint,
                                    null,
                                )
                            db.weightRecordDao().insert(record)
                            db.enqueueWeight(record, ids.newId())
                            WeightCurrentProfileUpdater(outbox).update(db, userId)
                            DomainResult.Success(record.toDomain())
                        }
                    } ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (databases.current.value === opened) scheduler?.enqueue(userId, java.time.Duration.ofSeconds(1))
                result
            }

        override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult> =
            databases.write { db, userId ->
                val opened = databases.current.value ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (opened.database !== db || opened.userId != userId) {
                    return@write DomainResult.Failure(DomainError.Unauthenticated)
                }
                val result =
                    databases.withOpened(opened) {
                        db.withTransaction {
                            var imported = 0
                            var duplicates = 0
                            var outOfRange = 0
                            val fallbackZone = clock.zoneId()
                            val latestAllowed = clock.now().plusSeconds(300)
                            for (item in items) {
                                if (!item.weightKg.isFinite() || item.weightKg !in WEIGHT_RANGE || item.measuredAt.isAfter(latestAllowed)) {
                                    outOfRange++
                                } else if (db.weightRecordDao().healthConnectRecord(userId.toString(), item.externalRecordId) != null) {
                                    duplicates++
                                } else {
                                    val record =
                                        newRecord(
                                            userId,
                                            item.measuredAt,
                                            item.zoneOffset ?: fallbackZone,
                                            item.weightKg,
                                            WeightRecordSource.HEALTH_CONNECT,
                                            WeightEntryPoint.HEALTH_CONNECT,
                                            item.externalRecordId,
                                        )
                                    db.weightRecordDao().insert(record)
                                    db.enqueueWeight(record, ids.newId())
                                    imported++
                                }
                            }
                            if (imported > 0) WeightCurrentProfileUpdater(outbox).update(db, userId)
                            DomainResult.Success(HcImportResult(imported, duplicates, outOfRange))
                        }
                    } ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (result.value.imported > 0 &&
                    databases.current.value === opened
                ) {
                    scheduler?.enqueue(userId, java.time.Duration.ofSeconds(1))
                }
                result
            }

        private fun newRecord(
            userId: Id,
            measuredAt: Instant,
            zoneId: ZoneId,
            weightKg: Double,
            source: WeightRecordSource,
            entryPoint: WeightEntryPoint,
            externalRecordId: String?,
        ): WeightRecordEntity =
            WeightRecordEntity(
                id = ids.newId().toString(),
                userId = userId.toString(),
                measuredAt = measuredAt,
                zoneId = zoneId,
                localDate = measuredAt.atZone(zoneId).toLocalDate(),
                weightKg = weightKg,
                source = source,
                entryPoint = entryPoint,
                externalRecordId = externalRecordId,
                createdAt = clock.now(),
                revision = null,
                updatedAt = null,
                changeSeq = null,
                syncState = SyncState.PENDING,
            )

        private companion object {
            val WEIGHT_RANGE = 30.0..200.0
            val MANUAL_ENTRY_POINTS =
                setOf(WeightEntryPoint.ONBOARDING, WeightEntryPoint.GOAL_CHANGE, WeightEntryPoint.RECORDS, WeightEntryPoint.PROFILE)
        }
    }
