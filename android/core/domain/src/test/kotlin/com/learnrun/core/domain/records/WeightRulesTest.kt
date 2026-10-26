package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class WeightRulesTest {
    @Test
    fun `WEIGHT_SAME_DAY - 수동 입력 중 마지막 측정이 더 늦은 HC보다 우선한다`() {
        val earlyManual = record(1, "2026-10-22T07:00:00+09:00", 71.0)
        val latestManual = record(2, "2026-10-22T08:00:00+09:00", 70.5)
        val laterHc = record(3, "2026-10-22T21:00:00+09:00", 70.1, WeightRecordSource.HEALTH_CONNECT)
        val records = listOf(laterHc, latestManual, earlyManual)

        assertEquals(listOf(daily(latestManual)), DailyWeightSelector.select(records))
        assertEquals(70.5, CurrentWeightPolicy.select(records))
    }

    @Test
    fun `WEIGHT_MIXED - 수동 입력이 없는 날은 마지막 HC 측정을 쓴다`() {
        val older = record(1, "2026-10-22T07:00:00+09:00", 71.0, WeightRecordSource.HEALTH_CONNECT)
        val newer = record(2, "2026-10-22T21:00:00+09:00", 70.1, WeightRecordSource.HEALTH_CONNECT)

        assertEquals(listOf(daily(newer)), DailyWeightSelector.select(listOf(newer, older)))
        assertEquals(70.1, CurrentWeightPolicy.select(listOf(older, newer)))
    }

    @Test
    fun `WEIGHT_SAME_DAY - 수신 시각 대신 측정 시각으로 수동 입력과 HC를 고른다`() {
        for (source in WeightRecordSource.entries) {
            val delayed =
                record(1, "2026-10-22T07:00:00+09:00", 71.0, source)
                    .copy(createdAt = Instant.parse("2026-10-24T00:00:00Z"))
            val latest = record(2, "2026-10-22T08:00:00+09:00", 70.5, source)

            assertEquals(listOf(daily(latest)), DailyWeightSelector.select(listOf(delayed, latest)))
            assertEquals(70.5, CurrentWeightPolicy.select(listOf(latest, delayed)))
        }
    }

    @Test
    fun `WEIGHT_MIXED - 날짜별 대표값은 저장된 날짜순으로 나열한다`() {
        val first = record(1, "2026-10-21T08:00:00+09:00", 72.0)
        val second = record(2, "2026-10-22T08:00:00+09:00", 71.0, WeightRecordSource.HEALTH_CONNECT)
        val third = record(3, "2026-10-23T08:00:00+09:00", 70.5)

        assertEquals(
            listOf(daily(first), daily(second), daily(third)),
            DailyWeightSelector.select(listOf(third, first, second)),
        )
    }

    @Test
    fun `WEIGHT_SAME_DAY - 시간대가 달라도 저장된 같은 날짜에서 수동 입력을 우선한다`() {
        val manual = record(1, "2026-10-22T00:30:00+09:00", 70.5)
        val hc = record(2, "2026-10-22T23:30:00-07:00", 70.1, WeightRecordSource.HEALTH_CONNECT, "America/Los_Angeles")

        assertEquals(listOf(daily(manual)), DailyWeightSelector.select(listOf(hc, manual)))
        assertEquals(70.5, CurrentWeightPolicy.select(listOf(manual, hc)))
    }

    @Test
    fun `WEIGHT_MIXED - 현재 체중은 UTC 순서가 아닌 최신 저장 날짜의 대표값이다`() {
        val newerDate = record(1, "2026-10-23T00:30:00+09:00", 70.5, WeightRecordSource.HEALTH_CONNECT)
        val laterInstant = record(2, "2026-10-22T23:30:00-07:00", 71.0, zone = "America/Los_Angeles")

        assertEquals(
            listOf(daily(laterInstant), daily(newerDate)),
            DailyWeightSelector.select(listOf(newerDate, laterInstant)),
        )
        assertEquals(70.5, CurrentWeightPolicy.select(listOf(newerDate, laterInstant)))
    }

    @Test
    fun `WEIGHT_MIXED - 늦게 입력한 과거 수동 체중이 새 날짜 HC를 덮지 않는다`() {
        val newerHc = record(1, "2026-10-23T08:00:00+09:00", 70.1, WeightRecordSource.HEALTH_CONNECT)
        val oldManual =
            record(2, "2026-10-21T08:00:00+09:00", 72.0)
                .copy(createdAt = Instant.parse("2026-10-24T00:00:00Z"))

        assertEquals(70.1, CurrentWeightPolicy.select(listOf(newerHc, oldManual)))
        assertEquals(70.1, CurrentWeightPolicy.select(listOf(oldManual, newerHc)))
    }

    @Test
    fun `WEIGHT_EMPTY - 기록이 없으면 대표값은 없고 현재 체중은 null이다`() {
        assertEquals(emptyList<DailyWeight>(), DailyWeightSelector.select(emptyList()))
        assertNull(CurrentWeightPolicy.select(emptyList()))
    }

    @Test
    fun `WEIGHT_SAME_DAY - 측정 시각 동률은 수신 순서와 무관하게 큰 식별자를 고른다`() {
        for (source in WeightRecordSource.entries) {
            val first =
                record(1, "2026-10-22T08:00:00+09:00", 71.0, source)
                    .copy(createdAt = Instant.parse("2026-10-24T00:00:00Z"))
            val second = record(2, "2026-10-22T08:00:00+09:00", 70.5, source)
            val hc = record(3, "2026-10-22T08:00:00+09:00", 70.1, WeightRecordSource.HEALTH_CONNECT)
            val records = if (source == WeightRecordSource.MANUAL) listOf(first, second, hc) else listOf(first, second)

            assertEquals(listOf(daily(second)), DailyWeightSelector.select(records))
            assertEquals(listOf(daily(second)), DailyWeightSelector.select(records.reversed()))
            assertEquals(70.5, CurrentWeightPolicy.select(records))
            assertEquals(70.5, CurrentWeightPolicy.select(records.reversed()))
        }
    }

    @Test
    fun `WEIGHT_SAME_DAY - 선택하지 않은 원본과 입력 순서를 그대로 보존한다`() {
        val hc = record(1, "2026-10-22T21:00:00+09:00", 70.1, WeightRecordSource.HEALTH_CONNECT)
        val manual = record(2, "2026-10-22T08:00:00+09:00", 70.5)
        val records = mutableListOf(hc, manual)
        val originals = records.map { it.copy() }

        assertEquals(listOf(daily(manual)), DailyWeightSelector.select(records))
        assertEquals(70.5, CurrentWeightPolicy.select(records))
        assertEquals(originals, records)
    }

    private fun daily(record: WeightRecord) = DailyWeight(record.localDate, record.weightKg, record.source, record.id)

    private fun record(
        number: Int,
        measuredAt: String,
        weightKg: Double,
        source: WeightRecordSource = WeightRecordSource.MANUAL,
        zone: String = "Asia/Seoul",
    ): WeightRecord {
        val instant =
            java.time.OffsetDateTime
                .parse(measuredAt)
                .toInstant()
        val zoneId = ZoneId.of(zone)
        return WeightRecord(
            id = Id(UUID.fromString("00000000-0000-4000-8000-${number.toString().padStart(12, '0')}")),
            userId = Id(UUID.fromString("10000000-0000-4000-8000-000000000001")),
            measuredAt = instant,
            zoneId = zoneId,
            localDate = LocalDate.ofInstant(instant, zoneId),
            weightKg = weightKg,
            source = source,
            entryPoint = if (source == WeightRecordSource.MANUAL) WeightEntryPoint.RECORDS else WeightEntryPoint.HEALTH_CONNECT,
            externalRecordId = if (source == WeightRecordSource.HEALTH_CONNECT) "hc-$number" else null,
            createdAt = instant.plusSeconds(60),
            revision = null,
            updatedAt = null,
            changeSeq = null,
            syncState = SyncState.PENDING,
        )
    }
}
