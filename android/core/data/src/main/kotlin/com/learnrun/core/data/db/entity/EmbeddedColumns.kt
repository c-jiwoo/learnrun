package com.learnrun.core.data.db.entity

import androidx.room.ColumnInfo
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange

/** Goal을 typed 열로 펼친다. nullable로 embed하면 모든 열이 null일 때 Goal도 null이다. */
data class GoalColumns(
    @ColumnInfo(name = "axis") val axis: Axis,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "distance_meters") val distanceMeters: Double?,
    @ColumnInfo(name = "target_time_ms") val targetTimeMs: Long?,
    @ColumnInfo(name = "target_weight_kg") val targetWeightKg: Double?,
    @ColumnInfo(name = "period_weeks") val periodWeeks: Int?,
) {
    fun toDomain(): Goal = Goal(axis, durationMs, distanceMeters, targetTimeMs, targetWeightKg, periodWeeks)

    companion object {
        fun of(goal: Goal): GoalColumns =
            GoalColumns(goal.axis, goal.durationMs, goal.distanceMeters, goal.targetTimeMs, goal.targetWeightKg, goal.periodWeeks)
    }
}

data class PaceRangeColumns(
    @ColumnInfo(name = "fast_sec_per_km") val fastSecPerKm: Double,
    @ColumnInfo(name = "slow_sec_per_km") val slowSecPerKm: Double,
) {
    fun toDomain(): PaceRange = PaceRange(fastSecPerKm, slowSecPerKm)

    companion object {
        fun of(pace: PaceRange): PaceRangeColumns = PaceRangeColumns(pace.fastSecPerKm, pace.slowSecPerKm)
    }
}

fun Goal.toColumns(): GoalColumns = GoalColumns.of(this)

fun PaceRange.toColumns(): PaceRangeColumns = PaceRangeColumns.of(this)
