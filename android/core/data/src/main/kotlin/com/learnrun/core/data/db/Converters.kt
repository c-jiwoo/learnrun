package com.learnrun.core.data.db

import androidx.room.TypeConverter
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.ReportSections
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Room 공통 변환(data-model 공통 타입). Instant는 epoch millis INTEGER, 날짜·시간·zone은 ISO TEXT다.
 * 행으로 나눌 만큼 크지 않은 값 목록과 report 열(improvement)은 JSON TEXT로 둔다.
 */
class Converters {
    @TypeConverter
    fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun localDateToText(value: LocalDate?): String? = value?.toString()

    @TypeConverter
    fun textToLocalDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

    @TypeConverter
    fun localTimeToText(value: LocalTime?): String? = value?.format(HH_MM_SS)

    @TypeConverter
    fun textToLocalTime(value: String?): LocalTime? = value?.let(LocalTime::parse)

    @TypeConverter
    fun zoneIdToText(value: ZoneId?): String? = value?.id

    @TypeConverter
    fun textToZoneId(value: String?): ZoneId? = value?.let(ZoneId::of)

    @TypeConverter
    fun stringsToText(value: List<String>?): String? = value?.let { json.encodeToString(it) }

    @TypeConverter
    fun textToStrings(value: String?): List<String>? = value?.let { json.decodeFromString<List<String>>(it) }

    @TypeConverter
    fun numbersToText(value: Map<String, Double>?): String? = value?.let { json.encodeToString(it) }

    @TypeConverter
    fun textToNumbers(value: String?): Map<String, Double>? = value?.let { json.decodeFromString<Map<String, Double>>(it) }

    @TypeConverter
    fun daysToText(value: Set<Int>?): String? = value?.let { json.encodeToString(it.sorted()) }

    @TypeConverter
    fun textToDays(value: String?): Set<Int>? = value?.let { json.decodeFromString<List<Int>>(it).toSet() }

    @TypeConverter
    fun sensitiveReasonsToText(value: Set<SensitiveReason>?): String? =
        value?.let { set -> json.encodeToString(set.map { it.name }.sorted()) }

    @TypeConverter
    fun textToSensitiveReasons(value: String?): Set<SensitiveReason>? =
        value?.let { text -> json.decodeFromString<List<String>>(text).map { SensitiveReason.valueOf(it) }.toSet() }

    @TypeConverter
    fun groupsToText(value: Set<TrackingSupplementGroup>?): String? =
        value?.let { set -> json.encodeToString(set.map { it.name }.sorted()) }

    @TypeConverter
    fun textToGroups(value: String?): Set<TrackingSupplementGroup>? =
        value?.let { text -> json.decodeFromString<List<String>>(text).map { TrackingSupplementGroup.valueOf(it) }.toSet() }

    @TypeConverter
    fun improvementToText(value: Improvement?): String? =
        value?.let { json.encodeToString(ImprovementJson(it.kind.name, it.phraseKey, it.numbers)) }

    @TypeConverter
    fun textToImprovement(value: String?): Improvement? =
        value?.let { text ->
            val stored = json.decodeFromString<ImprovementJson>(text)
            Improvement(ImprovementKind.valueOf(stored.kind), stored.phraseKey, stored.numbers)
        }

    @TypeConverter
    fun elevationPointsToText(value: List<ElevationPoint>?): String? =
        value?.let { points -> json.encodeToString(points.map { ElevationPointJson(it.distanceMeters, it.elevationMeters) }) }

    @TypeConverter
    fun textToElevationPoints(value: String?): List<ElevationPoint>? =
        value?.let { text -> json.decodeFromString<List<ElevationPointJson>>(text).map { ElevationPoint(it.d, it.e) } }

    @TypeConverter
    fun reportSectionsToText(value: ReportSections?): String? =
        value?.let { json.encodeToString(ReportSectionsJson(it.good, it.shortfall, it.next)) }

    @TypeConverter
    fun textToReportSections(value: String?): ReportSections? =
        value?.let { text ->
            val stored = json.decodeFromString<ReportSectionsJson>(text)
            ReportSections(stored.good, stored.shortfall, stored.next)
        }

    // 018 세 칸. 서버 sections와 같은 키를 쓴다.
    @Serializable
    private data class ReportSectionsJson(
        val good: String,
        val shortfall: String,
        val next: String,
    )

    @Serializable
    private data class ImprovementJson(
        val kind: String,
        val phraseKey: String,
        val numbers: Map<String, Double>,
    )

    // 최대 4,000점이라 키를 짧게 둔다.
    @Serializable
    private data class ElevationPointJson(
        val d: Double,
        val e: Double?,
    )

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val HH_MM_SS: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
