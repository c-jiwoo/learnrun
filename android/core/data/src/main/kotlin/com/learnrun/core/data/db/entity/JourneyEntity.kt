package com.learnrun.core.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import java.time.Instant

/** 1.6.0 여정 머리. 활성 여정 하나 조건은 JourneyDao의 쓰기 트랜잭션에서 검사한다. */
@Entity(tableName = "journeys", indices = [Index(value = ["user_id", "ended_at"])])
data class JourneyEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "kind") val kind: JourneyKind,
    @ColumnInfo(name = "axis") val axis: Axis,
    @Embedded(prefix = "fixed_goal_") val fixedGoal: GoalColumns,
    @Embedded(prefix = "final_goal_") val finalGoal: GoalColumns,
    @ColumnInfo(name = "ladder_id") val ladderId: String,
    @ColumnInfo(name = "stage_count") val stageCount: Int,
    @ColumnInfo(name = "start_basis") val startBasis: JourneyStartBasis,
    @ColumnInfo(name = "start_basis_id") val startBasisId: String?,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "end_reason") val endReason: JourneyEndReason?,
)
