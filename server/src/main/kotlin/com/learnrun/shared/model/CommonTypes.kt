package com.learnrun.shared.model

import com.fasterxml.jackson.annotation.JsonInclude

enum class Axis {
    DURATION,
    DISTANCE,
    RECORD,
    WEIGHT,
}

/**
 * 축에 맞는 값만 채운다(data-model 공통 타입 Goal, 1.1.0).
 * schema가 additionalProperties=false이고 하위 값이 null을 허용하지 않아 null 필드는 직렬화하지 않는다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class Goal(
    val axis: Axis,
    val durationMs: Long? = null,
    val distanceMeters: Double? = null,
    val targetTimeMs: Long? = null,
    val targetWeightKg: Double? = null,
    val periodWeeks: Int? = null,
) {
    /** 위반 사유 목록. 비어 있으면 통과. */
    fun violations(): List<String> {
        val issues = mutableListOf<String>()
        durationMs?.let { if (it < 1) issues += "durationMs must be >= 1" }
        distanceMeters?.let { if (!it.isFinite() || it <= 0) issues += "distanceMeters must be > 0" }
        targetTimeMs?.let { if (it < 1) issues += "targetTimeMs must be >= 1" }
        targetWeightKg?.let { if (!it.isFinite() || it <= 0) issues += "targetWeightKg must be > 0" }
        periodWeeks?.let { if (it < 1) issues += "periodWeeks must be >= 1" }
        val allowed =
            when (axis) {
                Axis.DURATION -> setOf("durationMs")
                Axis.DISTANCE -> setOf("distanceMeters")
                Axis.RECORD -> setOf("distanceMeters", "targetTimeMs")
                Axis.WEIGHT -> setOf("targetWeightKg", "periodWeeks")
            }
        val filled =
            buildSet {
                if (durationMs != null) add("durationMs")
                if (distanceMeters != null) add("distanceMeters")
                if (targetTimeMs != null) add("targetTimeMs")
                if (targetWeightKg != null) add("targetWeightKg")
                if (periodWeeks != null) add("periodWeeks")
            }
        (filled - allowed).forEach { issues += "$it is not allowed for $axis" }
        when (axis) {
            Axis.DURATION -> if (durationMs == null) issues += "durationMs is required for DURATION"
            Axis.DISTANCE, Axis.RECORD -> if (distanceMeters == null) issues += "distanceMeters is required for $axis"
            Axis.WEIGHT -> Unit
        }
        return issues
    }
}

/** 0 < fastSecPerKm <= slowSecPerKm */
data class PaceRange(
    val fastSecPerKm: Double,
    val slowSecPerKm: Double,
) {
    fun violations(): List<String> =
        buildList {
            if (!fastSecPerKm.isFinite() || fastSecPerKm <= 0) add("fastSecPerKm must be > 0")
            if (!slowSecPerKm.isFinite() || slowSecPerKm <= 0) add("slowSecPerKm must be > 0")
            if (fastSecPerKm > slowSecPerKm) add("fastSecPerKm must be <= slowSecPerKm")
        }
}
