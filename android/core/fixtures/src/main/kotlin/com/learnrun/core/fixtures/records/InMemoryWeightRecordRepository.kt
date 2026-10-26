package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.records.DailyWeight
import com.learnrun.core.domain.records.HcImportResult
import com.learnrun.core.domain.records.HealthConnectWeight
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecord
import com.learnrun.core.domain.records.WeightRecordRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 011 Foundational 전까지 쓰는 [WeightRecordRepository]. 011 data-model 1절의 원본 중복·범위·일별 대표값 규칙을 메모리에서 흉내 낸다.
 *
 * - 같은 `externalRecordId`는 한 번만 남긴다. 30~200kg 밖은 넣지 않는다.
 * - 넣은 뒤 가장 최근 날짜의 일별 대표값(같은 날 직접 입력 중 최신, 없으면 Health Connect 중 최신)을 001 프로필 현재 체중으로 맞춘다.
 * - [seedManual]은 011·002의 직접 입력 대신 테스트가 쓴다.
 */
class InMemoryWeightRecordRepository(
    private val profiles: ProfileRepository,
    private val zoneId: ZoneId,
) : WeightRecordRepository {
    data class Entry(
        val externalRecordId: String?,
        val measuredAt: Instant,
        val localDate: LocalDate,
        val weightKg: Double,
        val manual: Boolean,
    )

    private val entries = mutableListOf<Entry>()
    var failure: DomainResult.Failure? = null

    val records: List<Entry> get() = entries.toList()

    // 013 import 전용 fixture다. 조회·직접 입력은 실제 011 저장소 테스트에서 검증한다.
    override fun observeAll(): Flow<List<WeightRecord>> = error("Health Connect import fixture only")

    override fun observeDaily(range: LocalDateRange): Flow<List<DailyWeight>> = error("Health Connect import fixture only")

    override fun observeLatest(): Flow<WeightRecord?> = error("Health Connect import fixture only")

    override suspend fun addManual(
        input: ManualWeightInput,
        entryPoint: WeightEntryPoint,
    ): DomainResult<WeightRecord> = error("Use seedManual in the Health Connect import fixture")

    suspend fun seedManual(
        measuredAt: Instant,
        weightKg: Double,
    ) {
        entries += Entry(null, measuredAt, measuredAt.atZone(zoneId).toLocalDate(), weightKg, manual = true)
        applyCurrentWeight()
    }

    override suspend fun upsertFromHealthConnect(items: List<HealthConnectWeight>): DomainResult<HcImportResult> {
        failure?.let { return it }
        var imported = 0
        var duplicate = 0
        var outOfRange = 0
        items.forEach { item ->
            when {
                entries.any { it.externalRecordId == item.externalRecordId } -> {
                    duplicate++
                }

                item.weightKg !in OnboardingRules.WEIGHT_KG -> {
                    outOfRange++
                }

                else -> {
                    val localDate = item.measuredAt.atZone(item.zoneOffset ?: zoneId).toLocalDate()
                    entries += Entry(item.externalRecordId, item.measuredAt, localDate, item.weightKg, manual = false)
                    imported++
                }
            }
        }
        if (imported > 0) applyCurrentWeight()
        return DomainResult.Success(HcImportResult(imported, duplicate, outOfRange))
    }

    private suspend fun applyCurrentWeight() {
        val latestDate = entries.maxOfOrNull { it.localDate } ?: return
        val sameDay = entries.filter { it.localDate == latestDate }
        val representative = (sameDay.filter { it.manual }.ifEmpty { sameDay }).maxBy { it.measuredAt }
        if (profiles.observe().first().currentWeightKg == representative.weightKg) return
        profiles.patch(ProfilePatch(currentWeightKg = Patch.Set(representative.weightKg)))
    }
}
