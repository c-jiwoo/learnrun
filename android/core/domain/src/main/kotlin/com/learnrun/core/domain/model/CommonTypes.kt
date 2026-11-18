package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import com.learnrun.core.domain.common.validationFailure
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/** UUIDv4 식별자(data-model 공통 타입). Room TEXT, wire는 소문자 UUID 문자열이다. */
@JvmInline
value class Id(
    val value: UUID,
) {
    override fun toString(): String = value.toString()

    companion object {
        private val UUID_V4 = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")

        fun parse(
            text: String,
            field: String = "id",
        ): DomainResult<Id> =
            if (UUID_V4.matches(text)) {
                DomainResult.Success(Id(UUID.fromString(text)))
            } else {
                validationFailure(ValidationCodes.INVALID_FORMAT, field)
            }
    }
}

typealias UserId = Id
typealias RunId = Id

enum class Axis {
    DURATION,
    DISTANCE,
    RECORD,
    WEIGHT,
}

enum class RunMode {
    PHONE,
    PHONE_WATCH,
    WATCH,
}

enum class PhonePosition {
    POCKET,
    ARMBAND,
    HAND,
}

/**
 * 목표. 축에 맞는 값만 채운다(1.6.0).
 * 시간 고정은 목표 거리를, 거리 고정은 목표 기록을 선택으로 더 둔다. 프로필 RECORD·WEIGHT는 유지한다.
 */
data class Goal(
    val axis: Axis,
    val durationMs: Long? = null,
    val distanceMeters: Double? = null,
    val targetTimeMs: Long? = null,
    val targetWeightKg: Double? = null,
    val periodWeeks: Int? = null,
) {
    fun validate(): DomainResult<Goal> =
        validated {
            atLeast(durationMs, 1, "durationMs")
            number(distanceMeters, "distanceMeters", exclusiveMin = 0.0)
            atLeast(targetTimeMs, 1, "targetTimeMs")
            number(targetWeightKg, "targetWeightKg", exclusiveMin = 0.0)
            atLeast(periodWeeks, 1, "periodWeeks")

            val allowed =
                when (axis) {
                    Axis.DURATION -> setOf("durationMs", "distanceMeters")
                    Axis.DISTANCE -> setOf("distanceMeters", "targetTimeMs")
                    Axis.RECORD -> setOf("distanceMeters", "targetTimeMs")
                    Axis.WEIGHT -> setOf("targetWeightKg", "periodWeeks")
                }
            val values =
                listOf(
                    "durationMs" to durationMs,
                    "distanceMeters" to distanceMeters,
                    "targetTimeMs" to targetTimeMs,
                    "targetWeightKg" to targetWeightKg,
                    "periodWeeks" to periodWeeks,
                )
            values.forEach { (name, value) -> if (name !in allowed) absent(value, name) }
            when (axis) {
                Axis.DURATION -> required(durationMs, "durationMs")
                Axis.DISTANCE, Axis.RECORD -> required(distanceMeters, "distanceMeters")
                Axis.WEIGHT -> Unit
            }
        }
}

/** 목표 페이스 범위(sec/km). 0 < fast ≤ slow. */
data class PaceRange(
    val fastSecPerKm: Double,
    val slowSecPerKm: Double,
) {
    fun validate(): DomainResult<PaceRange> =
        validated {
            number(fastSecPerKm, "fastSecPerKm", exclusiveMin = 0.0)
            number(slowSecPerKm, "slowSecPerKm", exclusiveMin = 0.0)
            check(fastSecPerKm <= slowSecPerKm, "fastSecPerKm", ValidationCodes.OUT_OF_RANGE)
        }
}

/** 시작 시각을 시작 당시 시간대로 고정한 달력 소속(FR-022). 저장 뒤 다시 계산하지 않는다. */
data class CalendarPlacement(
    val zoneId: ZoneId,
    val localDate: LocalDate,
    val belongingWeek: LocalDate,
)

object RunCalendar {
    fun localDateOf(
        at: Instant,
        zoneId: ZoneId,
    ): LocalDate = at.atZone(zoneId).toLocalDate()

    /** 그 날짜가 속한 주의 월요일. */
    fun belongingWeekOf(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun placementOf(
        at: Instant,
        zoneId: ZoneId,
    ): CalendarPlacement {
        val localDate = localDateOf(at, zoneId)
        return CalendarPlacement(zoneId, localDate, belongingWeekOf(localDate))
    }
}
